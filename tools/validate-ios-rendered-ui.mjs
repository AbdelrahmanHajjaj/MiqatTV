import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describeIOSSharedUi } from './ui-enforcement-ios.mjs';

const containers = new Set([
  'Form', 'ForEach', 'Group', 'HStack', 'LazyHStack', 'LazyVStack', 'List', 'NavigationLink',
  'NavigationStack', 'ScrollView', 'ScrollViewReader', 'Section', 'TabView', 'TimelineView',
  'ToolbarItem', 'ToolbarItemGroup', 'VStack', 'WindowGroup', 'ZStack',
]);
const modifiers = new Set([
  'background', 'fullScreenCover', 'navigationDestination', 'overlay', 'popover',
  'safeAreaInset', 'sheet', 'tabItem', 'toolbar',
]);
const typeDeclarations = new Set(['actor', 'class', 'enum', 'extension', 'protocol', 'struct']);
const definitionType = 'SharedPhoneUiDefinition';
const swiftName = /^[\p{L}_][\p{L}\p{N}_]*$/u;
const resultControlStatements = new Set(['if', 'else', 'guard', 'switch', 'for', 'while', 'do', 'catch']);
const renderers = {
  action: new Set(['button', 'disclosure', 'link']),
  choice: new Set(['identify', 'picker']),
  number: new Set(['minute', 'stepper']),
  toggle: new Set(['toggle']),
};
const values = tokens => tokens.map(token => token.value).join(' ');
function firstArgument(tokens) {
  const comma = tokens.findIndex(token => token.value === ',');
  return comma < 0 ? tokens : tokens.slice(0, comma);
}

export function readIOSSwiftSources(directory) {
  return new Map(readdirSync(directory, { recursive: true }).filter(name => name.endsWith('.swift'))
    .map(name => [name, readFileSync(join(directory, name), 'utf8')]));
}

function tokenize(source) {
  let offset = 0, line = 1;
  const advance = length => {
    line += source.slice(offset, offset + length).split('\n').length - 1;
    offset += length;
  };
  function tokens(end = '') {
    const result = [];
    while (offset < source.length) {
      const character = source[offset];
      if (character === end) { advance(1); return result; }
      const start = line;
      if (/\s/.test(character)) { advance(1); continue; }
      if (source.startsWith('//', offset)) {
        const newline = source.indexOf('\n', offset);
        advance((newline < 0 ? source.length : newline) - offset);
        continue;
      }
      if (source.startsWith('/*', offset)) {
        advance(2);
        let depth = 1;
        while (offset < source.length && depth) {
          if (source.startsWith('/*', offset)) { depth++; advance(2); }
          else if (source.startsWith('*/', offset)) { depth--; advance(2); }
          else advance(1);
        }
        continue;
      }
      const quote = /^(#*)("""|")/.exec(source.slice(offset));
      if (quote) {
        const close = quote[2] + quote[1];
        const escape = '\\' + quote[1];
        const interpolations = [];
        advance(quote[0].length);
        while (offset < source.length) {
          if (source.startsWith(close, offset)) { advance(close.length); break; }
          if (source.startsWith(escape, offset)) {
            advance(escape.length);
            if (source[offset] === '(') {
              advance(1);
              interpolations.push({value: '(', children: tokens(')')});
            }
            else advance(1);
          } else advance(1);
        }
        result.push({ value: 'literal', line: start, end: line, children: interpolations });
        continue;
      }
      const paired = { '(': ')', '[': ']', '{': '}' }[character];
      if (paired) {
        advance(1);
        const children = tokens(paired);
        result.push({ value: character, children, line: start, end: line });
        continue;
      }
      const value = /^(?:[#_$\p{L}][_$\p{L}\p{N}]*|\d+(?:\.\d+)?|->|&&|\|\|)/u.exec(source.slice(offset))?.[0] ?? character;
      const ternary = value === '?' &&
        (/[\s\0]/.test(source[offset - 1] ?? '') || source.slice(offset - 2, offset) === '*/') &&
        (/[\s\0]/.test(source[offset + 1] ?? '') || source.startsWith('/*', offset + 1) || source.startsWith('//', offset + 1));
      advance(value.length);
      result.push({ value, line: start, end: line, ternary });
    }
    if (end) throw new Error('Cannot read iPhone SwiftUI source: missing ' + end);
    return result;
  }
  return tokens();
}

function memberOwner(type, enclosingType, aliases) {
  const owner = type === 'Self' ? enclosingType : type;
  return aliases?.has(owner) ? aliases.get(owner) : owner;
}

function rejectUnavailableMember(type, member, {unavailable}, fileName, enclosingType) {
  const owner = memberOwner(type, enclosingType);
  const message = unavailable.get(owner + '.' + member.value);
  if (message) throw new Error(message + ' in ' + fileName + ':' + member.line);
}

function rejectUnknownMember(type, member, namespace, fileName) {
  if (namespace && swiftName.test(member.value) && !['self', 'Type'].includes(member.value) &&
      (namespace.kind !== 'binding' || /^bind[A-Z]/.test(member.value)) && !namespace.members.has(member.value))
    throw new Error('Unknown iPhone UI ' + namespace.kind + ' ' + type + '.' + member.value +
      ' in ' + fileName + ':' + member.line);
}

function rejectTypedEnumMember(type, member, catalog, fileName, enclosingType) {
  const owner = memberOwner(type.name, enclosingType, catalog.aliases);
  rejectUnavailableMember(owner, member, catalog, fileName);
  const namespace = catalog.namespaces.get(owner);
  if (namespace?.kind === 'case' && !(type.optional && ['some', 'none'].includes(member.value)))
    rejectUnknownMember(owner, member, namespace, fileName);
}

function literalAnnotation(tokens, start) {
  const token = tokens[start];
  if (!token) return;
  const usesBrackets = token.value === '[';
  const typeName = token.value === 'Swift' && tokens[start + 1]?.value === '.' ? start + 2 : start;
  const generic = tokens[typeName + 1]?.value === '<' && tokens[typeName].value;
  let type = { name: token.value }, end = start + 1;
  if (usesBrackets || ['Array', 'Optional'].includes(generic)) {
    const inner = usesBrackets ? token.children : tokens;
    const element = literalAnnotation(inner, usesBrackets ? 0 : typeName + 2);
    if (!element || (usesBrackets ? element.end !== inner.length : inner[element.end]?.value !== '>')) return;
    type = generic === 'Optional' ? {...element.type, optional: (element.type.optional ?? 0) + 1} : {element: element.type};
    if (!usesBrackets) end = element.end + 1;
  } else if (!swiftName.test(token.value)) return;
  while (tokens[end]?.value === '?' || tokens[end]?.value === '!') {
    type.optional = (type.optional ?? 0) + 1;
    end++;
  }
  return { type, end };
}

function rejectUnavailableArrayMembers(type, literal, catalog, fileName, enclosingType) {
  const items = literal.children;
  let start = 0;
  for (let end = 0; end <= items.length; end++) {
    if (end < items.length && items[end].value !== ',') continue;
    rejectUnavailableResult(type.element, items.slice(start, end), catalog, fileName, enclosingType);
    start = end + 1;
  }
}

function isFunctionResult(tokens, start) {
  let parameters = start - 2;
  while (['async', 'throws', 'rethrows'].includes(tokens[parameters]?.value)) parameters--;
  return tokens[parameters]?.value === '(' && tokens[parameters - 2]?.value === 'func';
}

function controlStart(statement) {
  return statement[1]?.value === ':' && swiftName.test(statement[0].value) ? 2 : 0;
}

function* resultControlBodies(statement) {
  const start = controlStart(statement);
  const control = statement[start]?.value;
  if (control === 'repeat') {
    const block = statement[start + 1];
    if (block?.value === '{') yield block.children;
    return;
  }
  if (!resultControlStatements.has(control)) return;
  for (let i = start + 1; i < statement.length; i++) {
    if (statement[i].value !== '{') continue;
    const next = statement[i + 1]?.value;
    if (next === undefined || next === 'else' && (control === 'if' || control === 'else') ||
        next === 'catch' && (control === 'do' || control === 'catch'))
      yield statement[i].children;
  }
}

function ternaryBranches(tokens) {
  const conditionEnd = tokens.findIndex(token => token.ternary);
  if (conditionEnd < 1) return [];
  let nested = 0;
  for (let i = conditionEnd + 1; i < tokens.length; i++) {
    if (tokens[i].ternary) nested++;
    else if (tokens[i].value === ':') {
      if (!nested) return [tokens.slice(conditionEnd + 1, i), tokens.slice(i + 1)];
      nested--;
    }
  }
  return [];
}

function* switchExpressionResults(tokens) {
  let branch;
  for (const statement of statements(tokens, true)) {
    if (['case', 'default'].includes(statement[0].value)) {
      if (branch?.length === 1) yield branch[0];
      branch = [];
    } else branch?.push(statement);
  }
  if (branch?.length === 1) yield branch[0];
}

function withoutParentheses(tokens) {
  while (tokens.length === 1 && tokens[0].value === '(') tokens = tokens[0].children;
  return tokens;
}

function optionalPayloadType(type, callee) {
  if (values(callee) !== '. some') {
    const name = callee[0]?.value === 'Swift' && callee[1]?.value === '.' ? 2 : 0;
    if (callee[name]?.value !== 'Optional') return;
    const annotation = callee[name + 1]?.value === '<' && literalAnnotation(callee, 0);
    const member = callee.slice(annotation ? annotation.end : name + 1);
    if (member.length && values(member) !== '. some') return;
    if (annotation) type = annotation.type;
  }
  return {...type, optional: type.optional - 1};
}

function rejectUnavailableResult(type, result, catalog, fileName, enclosingType) {
  result = withoutParentheses(result);
  const call = result.at(-1);
  const payload = type.optional && call?.value === '(' && optionalPayloadType(type, result.slice(0, -1));
  if (payload)
    rejectUnavailableResult(payload, call.children, catalog, fileName, enclosingType);
  else if (type.name && result.length === 2 && result[0].value === '.')
    rejectTypedEnumMember(type, result[1], catalog, fileName, enclosingType);
  else if (type.element && result.length === 1 && result[0].value === '[')
    rejectUnavailableArrayMembers(type, result[0], catalog, fileName, enclosingType);
  else if (result[0]?.value === 'if' && result.at(-1)?.value === '{' && result.some(token => token.value === 'else')) {
    for (const branch of resultControlBodies(result))
      rejectUnavailableResults(type, branch, catalog, fileName, enclosingType);
  } else if (result[0]?.value === 'switch' && result.at(-1)?.value === '{') {
    for (const branch of switchExpressionResults(result.at(-1).children))
      rejectUnavailableResult(type, branch, catalog, fileName, enclosingType);
  } else {
    for (const branch of ternaryBranches(result))
      rejectUnavailableResult(type, branch, catalog, fileName, enclosingType);
  }
}

function rejectUnavailableResults(type, tokens, catalog, fileName, enclosingType, allowImplicit = true) {
  const body = statements(tokens);
  for (const statement of body) {
    for (const nested of resultControlBodies(statement))
      rejectUnavailableResults(type, nested, catalog, fileName, enclosingType, false);
    const explicit = statement[0].value === 'return';
    if (!explicit && (!allowImplicit || body.length !== 1)) continue;
    rejectUnavailableResult(type, explicit ? statement.slice(1) : statement, catalog, fileName, enclosingType);
  }
}

function initializerTokens(tokens, start) {
  let end = start;
  for (; end < tokens.length; end++) {
    const token = tokens[end];
    if (startsStatement(token, tokens[end - 1]) && !['as', 'is'].includes(token.value)) break;
    if (token.value === ',' && ([':', '='].includes(tokens[end + 2]?.value) || tokens[end + 3]?.value === ':')) break;
    if (token.value === '{') {
      const [observer, args, block] = token.children;
      if (['willSet', 'didSet'].includes(observer?.value) &&
          (args?.value === '{' || args?.value === '(' && block?.value === '{')) break;
    }
  }
  return tokens.slice(start, end);
}

function parameterTypes(tokens) {
  const types = new Map();
  let start = 0;
  for (let end = 0; end <= tokens.length; end++) {
    if (end < tokens.length && tokens[end].value !== ',') continue;
    const parameter = tokens.slice(start, end);
    const colon = parameter.findIndex(token => token.value === ':');
    const name = parameter[colon - 1]?.value;
    const annotation = colon > 0 && literalAnnotation(parameter, colon + 1);
    if (name) {
      const complete = annotation && (annotation.end === parameter.length || parameter[annotation.end]?.value === '=');
      types.set(name, complete ? annotation.type : undefined);
    }
    start = end + 1;
  }
  return types;
}

function callSignatures(tokens, inherited, bindings, catalog, enclosingType) {
  const calls = new Map(inherited);
  const declared = new Set(bindings);
  for (const name of declared) calls.delete(name);
  let conditional = 0;
  for (const statement of statements(tokens)) {
    if (statement[0].value === '#if') conditional++;
    if (statement[0].value === '#endif') conditional--;
    const index = statement.findIndex(token => ['func', 'let', 'var'].includes(token.value));
    if (index < 0) continue;
    const name = statement[index + 1]?.value;
    if (name === '(') calls.clear();
    if (!swiftName.test(name ?? '')) continue;
    calls.set(name, undefined);
    const parameters = statement[index + 2];
    if (!conditional && !declared.has(name) && statement[index].value === 'func' && parameters?.value === '(') {
      const items = parameters.children;
      const colon = items.findIndex(token => token.value === ':');
      const annotation = colon > 0 && literalAnnotation(items, colon + 1);
      if ((colon === 1 || colon === 2) && annotation && annotation.end === items.length)
        calls.set(name, {label: items[0].value, type: annotation.type, catalog, enclosingType});
    }
    declared.add(name);
  }
  return calls;
}

function rejectTypedCall(signature, argumentsList, fileName) {
  const start = controlStart(argumentsList);
  const label = start ? argumentsList[0].value : '_';
  if (signature.label === label && !argumentsList.some(token => token.value === ','))
    rejectUnavailableResult(signature.type, argumentsList.slice(start), signature.catalog, fileName, signature.enclosingType);
}

function rejectTypedSwitchCases(type, body, catalog, fileName, enclosingType) {
  for (const label of statements(body, true)) {
    if (label[0].value !== 'case') continue;
    let pattern = 1;
    while (pattern < label.length) {
      if (label[pattern].value === type.name || label[pattern].value === enclosingType && type.name === 'Self') pattern++;
      const member = label[pattern + 1];
      if (label[pattern]?.value !== '.' || !member) break;
      rejectTypedEnumMember(type, member, catalog, fileName, enclosingType);
      if (label[pattern + 2]?.value !== ',') break;
      pattern += 3;
    }
  }
}

function rejectUnavailableComparison(expression, localTypes, catalog, fileName, enclosingType) {
  const tokens = withoutParentheses(expression);
  const conditional = ternaryBranches(tokens);
  if (conditional.length) {
    const condition = tokens.slice(0, tokens.findIndex(token => token.ternary));
    for (const part of [condition, ...conditional])
      rejectUnavailableComparison(part, localTypes, catalog, fileName, enclosingType);
    return;
  }
  const logical = tokens.findIndex(token => token.value === '&&' || token.value === '||');
  if (logical >= 0) {
    rejectUnavailableComparison(tokens.slice(0, logical), localTypes, catalog, fileName, enclosingType);
    rejectUnavailableComparison(tokens.slice(logical + 1), localTypes, catalog, fileName, enclosingType);
    return;
  }
  const operator = tokens.findIndex((token, index) => ['=', '!'].includes(token.value) && tokens[index + 1]?.value === '=');
  if (operator < 1) return;
  const left = withoutParentheses(tokens.slice(0, operator));
  const right = withoutParentheses(tokens.slice(operator + 2));
  const [reference, member] = left.length === 1 ? [left, right] : [right, left];
  if (reference.length !== 1 || member.length !== 2 || member[0].value !== '.') return;
  const type = localTypes.get(reference[0].value);
  if (type?.name) rejectUnavailableResult(type, member, catalog, fileName, enclosingType);
}

function rejectUnavailableCondition(expression, localTypes, catalog, fileName, enclosingType) {
  if (expression[0]?.value !== 'case') {
    rejectUnavailableComparison(expression, localTypes, catalog, fileName, enclosingType);
    return;
  }
  const equal = expression[3]?.value === '?' ? 4 : 3;
  if (expression[1]?.value !== '.' || expression[equal]?.value !== '=') return;
  const selector = withoutParentheses(expression.slice(equal + 1));
  if (selector.length !== 1) return;
  const type = localTypes.get(selector[0].value);
  if (type?.name) rejectUnavailableResult(type, expression.slice(1, 3), catalog, fileName, enclosingType);
}

function rejectBareMemberReference(expression, localTypes, catalog, fileName, enclosingType) {
  const tokens = withoutParentheses(expression);
  if (tokens.length === 1) {
    if (!localTypes.has(tokens[0].value))
      rejectUnavailableMember(enclosingType, tokens[0], catalog, fileName, enclosingType);
    return;
  }
  const call = tokens.at(-1);
  const callee = tokens.slice(0, -1);
  if (call?.value !== '(' || callee.length % 2 !== 1 ||
      !callee.every((token, index) => index % 2 ? token.value === '.' : swiftName.test(token.value))) return;
  for (let start = 0; start < call.children.length;) {
    const argument = firstArgument(call.children.slice(start));
    rejectBareMemberReference(argument.slice(controlStart(argument)), localTypes, catalog, fileName, enclosingType);
    start += argument.length + 1;
  }
}

function localFunctionDeclarations(bodyStatements) {
  return bodyStatements.filter(items => items[0].value === 'func' && swiftName.test(items[1]?.value ?? ''));
}

function rejectTypedLocalReferences(tokens, inherited, catalog, fileName, enclosingType, checkBare = false) {
  catalog = catalogWithAliases(tokens, catalog);
  const localTypes = new Map(inherited);
  const bodyStatements = statements(tokens);
  if (checkBare) {
    for (const items of localFunctionDeclarations(bodyStatements)) localTypes.set(items[1].value, undefined);
  }
  for (const items of bodyStatements) {
    const start = controlStart(items);
    const control = items[start]?.value;
    const expression = items.slice(start + (control === 'return' ? 1 : 0));
    rejectUnavailableComparison(expression, localTypes, catalog, fileName, enclosingType);
    if (checkBare) rejectBareMemberReference(expression, localTypes, catalog, fileName, enclosingType);
    if (control === 'let' || control === 'var') {
      const name = items[1]?.value;
      if (!swiftName.test(name ?? '')) continue;
      const annotation = items[2]?.value === ':' && literalAnnotation(items, 3);
      const equal = annotation ? annotation.end : 2;
      if (items[equal]?.value === '=') {
        const initializer = initializerTokens(items, equal + 1);
        rejectUnavailableComparison(initializer, localTypes, catalog, fileName, enclosingType);
        if (checkBare) rejectBareMemberReference(initializer, localTypes, catalog, fileName, enclosingType);
      }
      const alias = items.length === 4 && items[2]?.value === '=' && localTypes.get(items[3].value);
      localTypes.set(name, annotation ? annotation.type : alias || undefined);
    } else if (control === 'switch' || control === 'return' && items[start + 1]?.value === 'switch') {
      const [selector, body] = items.slice(start + (control === 'switch' ? 1 : 2));
      const name = selector?.value === '(' && selector.children.length === 1 ? selector.children[0].value : selector?.value;
      const type = localTypes.get(name);
      if (type?.name && body?.value === '{') rejectTypedSwitchCases(type, body.children, catalog, fileName, enclosingType);
    } else {
      let type = localTypes.get(control);
      let assignment = start + 1;
      while (type?.element && items[assignment]?.value === '[') {
        type = type.element;
        assignment++;
      }
      if (type && items[assignment]?.value === '=' && items[assignment + 1]?.value !== '=') {
        const result = items.slice(assignment + 1);
        rejectUnavailableResult(type, result, catalog, fileName, enclosingType);
        rejectUnavailableComparison(result, localTypes, catalog, fileName, enclosingType);
        if (checkBare) rejectBareMemberReference(result, localTypes, catalog, fileName, enclosingType);
        continue;
      }
      for (const body of resultControlBodies(items)) {
        const prefix = items.slice(start, items.findIndex(token => token.children === body));
        const clause = control === 'guard' ? prefix : prefix.slice(prefix.findLastIndex(token =>
          token.value === 'else' || token.value === 'catch') + 1);
        if (['if', 'guard', 'while'].includes(clause[0]?.value))
          rejectUnavailableCondition(clause.slice(1, control === 'guard' ? -1 : undefined),
            localTypes, catalog, fileName, enclosingType);
        const introduced = clause.flatMap((token, index) => ['let', 'var'].includes(token.value) ? [clause[index + 1]?.value] : []);
        if (control === 'for' && clause[1]?.value !== 'case') introduced.push(clause[1]?.value);
        const nestedTypes = introduced.every(name => swiftName.test(name ?? ''))
          ? new Map([...localTypes].filter(([name]) => !introduced.includes(name))) : new Map();
        rejectTypedLocalReferences(body, control === 'guard' ? localTypes : nestedTypes,
          catalog, fileName, enclosingType, checkBare);
        if (control === 'guard') for (const name of localTypes.keys()) if (!nestedTypes.has(name)) localTypes.delete(name);
      }
    }
  }
}

function aliasTarget(name, declarations, inherited) {
  const seen = new Set();
  while (declarations.has(name)) {
    if (seen.has(name)) return;
    seen.add(name);
    name = declarations.get(name);
  }
  return inherited?.has(name) ? inherited.get(name) : name;
}

function* scopedDeclarations(tokens, isDeclaration) {
  const fileAccess = new Set(['private', 'fileprivate']);
  let precedingFileAccess = false;
  let conditional = 0;
  for (const statement of statements(tokens)) {
    if (statement[0].value === '#if') conditional++;
    if (statement[0].value === '#endif') conditional--;
    const index = statement.findIndex(isDeclaration);
    if (index < 0) {
      precedingFileAccess = statement.length === 1 && fileAccess.has(statement[0].value);
      continue;
    }
    const fileScoped = precedingFileAccess || statement.slice(0, index).some(token => fileAccess.has(token.value));
    precedingFileAccess = false;
    yield {statement, index, fileScoped, conditional};
  }
}

function qualifiedName(parts) {
  if (parts.length % 2 === 1 && parts.every((part, index) => index % 2 ? part === '.' : swiftName.test(part)))
    return parts.join('');
}

function aliasDeclarations(tokens, exported) {
  const declared = new Map();
  if (!tokens.some(token => token.value === 'typealias')) return declared;
  for (const {statement, index, fileScoped, conditional} of scopedDeclarations(tokens, token => token.value === 'typealias')) {
    const [name, equals, ...target] = statement.slice(index + 1).map(token => token.value);
    if (!swiftName.test(name ?? '')) continue;
    if (exported && !fileScoped) exported.add(name);
    const direct = !conditional && !declared.has(name) && equals === '=';
    declared.set(name, direct ? qualifiedName(target) : undefined);
  }
  return declared;
}

function catalogWithDeclaredAliases(declared, catalog) {
  if (!declared.size) return catalog;
  const aliases = new Map(catalog.aliases);
  for (const [name, target] of declared) aliases.set(name, aliasTarget(target, declared, catalog.aliases));
  return {...catalog, aliases};
}

function catalogWithAliases(tokens, catalog) {
  return catalogWithDeclaredAliases(aliasDeclarations(tokens), catalog);
}

function catalogInTypeBody(tokens, catalog, enclosingType) {
  const inheritedAliases = [...(catalog.aliases ?? [])];
  const aliasRoots = new Set(inheritedAliases.map(([name]) => name.split('.')[0]));
  const shadowed = new Set();
  for (const statement of statements(tokens)) {
    const index = statement.findIndex(token => typeDeclarations.has(token.value) && token.value !== 'extension');
    if (index < 0) continue;
    const name = statement[index + 1]?.value;
    if ((catalog.namespaces.has(name) || aliasRoots.has(name)) &&
        [':', '<', '{', 'where'].includes(statement[index + 2]?.value))
      shadowed.add(name);
  }
  const prefix = enclosingType && enclosingType + '.';
  const localPaths = prefix ? inheritedAliases.filter(([name]) => name.startsWith(prefix))
    .map(([name, owner]) => [name.slice(prefix.length), owner]).filter(([name]) => name.includes('.')) : [];
  if (!shadowed.size && !localPaths.length) return catalog;
  return {
    aliases: new Map([...inheritedAliases.filter(([name]) => !shadowed.has(name.split('.')[0])), ...localPaths]),
    namespaces: new Map([...catalog.namespaces].filter(([name]) => !shadowed.has(name))),
    unavailable: new Map([...catalog.unavailable].filter(([member]) => !shadowed.has(member.split('.')[0]))),
  };
}

function nominalAliases(file, catalog) {
  const aliases = new Map(), exported = new Set(), roots = new Set(), types = new Map();
  function addBody(body, inherited, path, moduleVisible, available) {
    const visibleMembers = new Set(), members = new Map();
    const declared = aliasDeclarations(body, visibleMembers);
    const scope = catalogWithDeclaredAliases(declared, catalogInTypeBody(body, inherited));
    for (const name of declared.keys()) {
      const qualified = path + '.' + name;
      const owner = scope.aliases.get(name);
      const resolved = scope.namespaces.has(owner) ? owner : undefined;
      members.set(name, resolved);
      aliases.set(qualified, available && !aliases.has(qualified) ? resolved : undefined);
      if (moduleVisible && visibleMembers.has(name)) exported.add(qualified);
    }
    return {scope, members, visibleMembers};
  }
  function collect(tokens, inherited, prefix, moduleVisible, unconditional) {
    for (const {statement, index, fileScoped, conditional} of scopedDeclarations(tokens,
      token => typeDeclarations.has(token.value) && token.value !== 'extension')) {
      const name = statement[index + 1]?.value;
      if (!swiftName.test(name ?? '') || ![':', '<', '{', 'where'].includes(statement[index + 2]?.value)) continue;
      const body = statement.find(token => token.value === '{');
      if (!body) continue;
      if (!prefix) roots.add(name);
      const path = prefix ? prefix + '.' + name : name;
      const visible = moduleVisible && !fileScoped;
      const available = unconditional && !conditional;
      const {scope, members, visibleMembers} = addBody(body.children, inherited, path, visible, available);
      types.set(path, {body: body.children, members, visibleMembers, moduleVisible: visible,
        available: available && !types.has(path)});
      collect(body.children, scope, path, visible, available);
    }
  }
  function addExtensions(moduleTypes) {
    for (const {statement, index, fileScoped, conditional} of scopedDeclarations(file, token => token.value === 'extension')) {
      const open = statement.findIndex(token => token.value === '{');
      if (open < 0) continue;
      const path = qualifiedName(statement.slice(index + 1, open).map(token => token.value));
      if (!path) continue;
      const local = roots.has(path.split('.')[0]);
      const type = local ? types.get(path) : moduleTypes.get(path);
      if (!type?.available) continue;
      const inherited = catalogInTypeBody(type.body, catalog);
      const visible = [...type.members].filter(([name]) => local || type.visibleMembers.has(name));
      addBody(statement[open].children, {...inherited, aliases: new Map([...(inherited.aliases ?? []), ...visible])},
        path, type.moduleVisible && !fileScoped, !conditional);
    }
  }
  collect(file, catalog, '', true, true);
  return {aliases, exported, roots, types, addExtensions};
}

function rejectQualifiedMember(owner, member, catalog, fileName) {
  rejectUnavailableMember(owner, member, catalog, fileName);
  rejectUnknownMember(owner, member, catalog.namespaces.get(owner), fileName);
}

function metatypeOwner(initializer, catalog, enclosingType, localBindings) {
  const expression = withoutParentheses(initializer);
  if (expression.at(-2)?.value !== '.' || expression.at(-1)?.value !== 'self') return;
  const type = qualifiedName(expression.slice(0, -2).map(token => token.value));
  const owner = localBindings.has(type) ? localBindings.get(type) : memberOwner(type, enclosingType, catalog.aliases);
  if (catalog.namespaces.has(owner)) return owner;
}

function rejectUnavailableReferences(tokens, catalog, fileName, enclosingType, typeBody, calls, bindings, localBindings = new Map()) {
  if (typeBody) catalog = catalogInTypeBody(tokens, catalog, enclosingType);
  catalog = catalogWithAliases(tokens, catalog);
  if (bindings) calls = callSignatures(tokens, calls, bindings, catalog, enclosingType);
  let declaredType;
  const functionBodies = new Map();
  const checkBare = typeBody && [...catalog.unavailable.keys()].some(member => member.startsWith(enclosingType + '.'));
  const bindingOwner = catalog.namespaces.get(enclosingType)?.kind === 'binding';
  const initializedLocals = new Map();
  if (!typeBody) {
    const body = statements(tokens);
    const declared = bindingOwner ? localFunctionDeclarations(body)
      .filter(items => items[2]?.value === '(' && !items[2].children.length).map(items => items[1].value) : [];
    const shadowed = [...(bindings ?? []), ...declared];
    if (shadowed.length) localBindings = new Map([...localBindings, ...shadowed.map(name => [name, undefined])]);
    for (const items of body) {
      const start = items.findIndex(token => !['private', 'fileprivate', 'internal', 'public'].includes(token.value));
      const kind = items[start]?.value;
      const name = items[start + 1]?.value;
      if (!['let', 'var'].includes(kind) || !swiftName.test(name ?? '')) continue;
      const equal = items.findIndex((token, index) => index > start + 1 && token.value === '=');
      if (equal >= 0) initializedLocals.set(items.at(-1),
        {name, initializer: kind === 'let' ? items.slice(equal + 1) : undefined});
    }
  }
  for (let i = 0; i < tokens.length; i++) {
    const token = tokens[i];
    let member;
    const previous = tokens[i - 1]?.value;
    const next = tokens[i + 1]?.value;
    if (typeDeclarations.has(token.value) && swiftName.test(next ?? '') &&
        ['.', ':', '<', '{', 'where'].includes(tokens[i + 2]?.value)) {
      declaredType = enclosingType && token.value !== 'extension' ? enclosingType + '.' + next : next;
      for (let j = i + 2; tokens[j]?.value === '.' && tokens[j + 1]; j += 2)
        declaredType += '.' + tokens[j + 1].value;
    }
    if (next === '.') member = tokens[i + 2];
    const parameters = token.value === 'func' && tokens[i + 2]?.value === '(' ? tokens[i + 2].children : null;
    const computedProperty = checkBare && token.value === 'var' && tokens[i + 2]?.value === ':';
    if (parameters || computedProperty) {
      for (let j = i + 3; j < tokens.length && !startsStatement(tokens[j], tokens[j - 1]); j++) {
        if (tokens[j].value === '=') break;
        if (tokens[j].value !== '{') continue;
        const body = tokens[j].children;
        const getter = computedProperty && body[0]?.value === 'get' && body[1]?.value === '{' ? body[1].children : body;
        const types = parameterTypes(parameters ?? []);
        if (parameters) functionBodies.set(tokens[j], [...types.keys()]);
        rejectTypedLocalReferences(getter, types, catalog, fileName, enclosingType, checkBare);
        break;
      }
    }
    const property = previous === ':' && tokens[i - 3]?.value === 'var';
    const functionResult = previous === '->' && isFunctionResult(tokens, i);
    if (previous === ':' || functionResult) {
      const annotation = literalAnnotation(tokens, i);
      const followingType = tokens[annotation?.end];
      if (followingType?.value === '=') {
        rejectUnavailableResult(annotation.type, initializerTokens(tokens, annotation.end + 1),
          catalog, fileName, enclosingType);
      } else if (followingType?.value === '{' && (property || functionResult)) {
        const body = followingType.children;
        const getter = property && body[0]?.value === 'get' && body[1]?.value === '{' ? body[1].children : body;
        rejectUnavailableResults(annotation.type, getter, catalog, fileName, enclosingType);
      }
    }
    if (member && previous !== '.') {
      const owner = localBindings.has(token.value) ? localBindings.get(token.value) :
        memberOwner(token.value, enclosingType, catalog.aliases);
      rejectQualifiedMember(owner, member, catalog, fileName);
      let qualifier = owner;
      for (let part = i + 2; qualifier && tokens[part + 1]?.value === '.' && tokens[part + 2] &&
          swiftName.test(tokens[part].value); part += 2) {
        qualifier += '.' + tokens[part].value;
        if (catalog.aliases?.has(qualifier))
          rejectQualifiedMember(catalog.aliases.get(qualifier), tokens[part + 2], catalog, fileName);
      }
    }
    const signature = calls?.get(token.value);
    if (signature && next === '(' && previous !== '.' && previous !== 'func')
      rejectTypedCall(signature, tokens[i + 1].children, fileName);
    if (bindingOwner && next === '(' && !tokens[i + 1].children.length &&
        previous !== '.' && previous !== 'func' && !localBindings.has(token.value))
      rejectUnavailableMember(enclosingType, token, catalog, fileName, enclosingType);
    if (token.children) {
      const bodyType = token.value === '{' ? declaredType : undefined;
      const scopedBindings = functionBodies.get(token) ?? (bodyType ? [] : undefined);
      rejectUnavailableReferences(token.children, catalog, fileName,
        bodyType ?? enclosingType, Boolean(bodyType), token.value === '{' && !scopedBindings ? undefined : calls,
        scopedBindings, localBindings);
      if (bodyType) declaredType = undefined;
    }
    const initialized = initializedLocals.get(token);
    if (initialized) {
      const {name, initializer} = initialized;
      const owner = initializer && metatypeOwner(initializer, catalog, enclosingType, localBindings);
      localBindings = new Map([...localBindings, [name, owner]]);
    }
  }
}

function addNamespaceHelpers(file, namespaces) {
  for (const declaration of statements(file)) {
    const type = declaration.findIndex(token => typeDeclarations.has(token.value));
    if (type < 0 || declaration[type + 2]?.value === '.') continue;
    const namespace = namespaces.get(declaration[type + 1]?.value);
    if (!namespace || (declaration[type].value !== 'extension' && namespace.kind !== 'binding')) continue;
    const body = declaration.find(token => token.value === '{');
    if (!body) continue;
    for (const items of statements(body.children)) {
      const index = items.findIndex(token => ['func', 'let', 'var', 'typealias'].includes(token.value) ||
        typeDeclarations.has(token.value));
      if (index < 0) continue;
      const kind = items[index].value;
      const name = items[index + 1]?.value;
      if (swiftName.test(name ?? '') && (kind === 'typealias' || typeDeclarations.has(kind) ||
          items.slice(0, index).some(token => token.value === 'static'))) namespace.members.add(name);
    }
  }
}

function declarations(sources, catalog) {
  const types = new Map();
  const moduleAliases = new Map();
  const files = [...sources].map(([fileName, source]) => {
    const file = tokenize(source);
    const exported = new Set();
    const declared = aliasDeclarations(file, exported);
    for (const name of exported)
      moduleAliases.set(name, moduleAliases.has(name) ? undefined : aliasTarget(declared.get(name), declared));
    return {fileName, file, declared};
  });
  const moduleCatalog = catalogWithDeclaredAliases(moduleAliases, catalog);
  for (const {file} of files) addNamespaceHelpers(file, catalog.namespaces);
  const moduleTypes = new Map();
  for (const source of files) {
    source.catalog = catalogWithDeclaredAliases(source.declared, moduleCatalog);
    source.nominal = nominalAliases(source.file, source.catalog);
    for (const [path, type] of source.nominal.types) {
      if (type.moduleVisible) moduleTypes.set(path, moduleTypes.has(path) ? undefined : type);
    }
  }
  const qualifiedModule = new Map();
  for (const source of files) {
    source.nominal.addExtensions(moduleTypes);
    for (const name of source.nominal.exported)
      qualifiedModule.set(name, qualifiedModule.has(name) ? undefined : source.nominal.aliases.get(name));
  }
  const resolvedModule = catalogWithDeclaredAliases(moduleAliases, {...catalog, aliases: qualifiedModule});
  const counts = new Map();
  for (const source of files) {
    const {aliases, roots, types} = source.nominal;
    const visible = [...resolvedModule.aliases].filter(([name]) => {
      const [root, member] = name.split('.');
      return !member || !roots.has(root) || types.get(root) === moduleTypes.get(root);
    });
    source.catalog = catalogWithDeclaredAliases(source.declared, {...resolvedModule, aliases: new Map([...visible, ...aliases])});
    const calls = callSignatures(source.file, undefined, [], source.catalog);
    for (const name of calls.keys()) counts.set(name, (counts.get(name) ?? 0) + 1);
    source.calls = calls;
  }
  for (const {fileName, file, calls, catalog: fileCatalog} of files) {
    for (const name of calls.keys()) if (counts.get(name) > 1) calls.delete(name);
    rejectUnavailableReferences(file, fileCatalog, fileName, undefined, false, calls);
    let conditional = 0;
    for (let i = 0; i < file.length; i++) {
      if (file[i].value === '#if') conditional++;
      if (file[i].value === '#endif') conditional--;
      if (conditional || file[i].value !== 'struct') continue;
      const name = file[i + 1]?.value;
      const start = file.findIndex((token, index) => index > i && token.value === '{');
      if (start < 0) continue;
      const header = file.slice(i + 2, start);
      const attributes = [];
      for (let j = i - 1; file[j - 1]?.value === '@'; j -= 2) attributes.push(file[j].value);
      const root = attributes.includes('main') && header.some(token => token.value === 'App');
      if (!root && !header.some(token => token.value === 'View')) continue;
      const members = file[start].children;
      const type = { root, fileName, helpers: new Map() };
      for (let j = 0; j < members.length; j++) {
        const token = members[j];
        if (token.value === 'let' && values(members.slice(j - 2, j)) === '@ ViewBuilder' &&
            values(members.slice(j + 2, j + 5)) === ': ( ->' && !members[j + 3].children.length)
          type.builder = members[j + 1].value;
        if (token.value !== 'var' && token.value !== 'func') continue;
        const open = members.findIndex((entry, index) => index > j && entry.value === '{');
        if (open < 0) continue;
        const declaration = members.slice(j, open);
        const member = declaration[1]?.value;
        const signature = values(declaration);
        if (member === 'body' && /: some (?:Scene|View)$/.test(signature)) type.body = members[open].children;
        else if (token.value === 'func' && /-> some View$/.test(signature)) {
          const parameter = declaration.find(entry => entry.value === '(')?.children;
          type.helpers.set(member, {
            parameter: parameter ? firstArgument(parameter).findLast((entry, index, items) => items[index + 1]?.value === ':')?.value : null,
            body: members[open].children,
          });
        }
      }
      if (type.body) types.set(name, type);
    }
  }
  return types;
}

function startsStatement(token, previous) {
  return token.value === ';' || previous && token.line > previous.end &&
    !['.', '{', 'else', '?', ':'].includes(token.value) &&
    !['.', ',', ':', '=', '&&', '||', '?'].includes(previous.value);
}

function statements(tokens, keepCaseLabels = false) {
  const result = [];
  let statement = [];
  for (const token of tokens) {
    const previous = statement.at(-1);
    if (startsStatement(token, previous)
        && !(token.value === 'while' && statement[controlStart(statement)]?.value === 'repeat')) {
      result.push(statement);
      statement = [];
    }
    if (token.value === ':' && ['case', 'default'].includes(statement[0]?.value)) {
      if (keepCaseLabels) result.push(statement);
      statement = [];
    }
    else if (token.value !== ';') statement.push(token);
  }
  return [...result, statement].filter(items => items.length);
}

function mentionsName(tokens, name) {
  return tokens.some(token => token.value === name || token.children && mentionsName(token.children, name));
}

function* localBindingPatterns(items) {
  const declaration = items[0]?.value === 'let' || items[0]?.value === 'var';
  for (let start = 0; start < items.length;) {
    const clause = firstArgument(items.slice(start));
    const binding = clause.findIndex(token => token.value === 'let' || token.value === 'var');
    if (declaration || binding >= 0) {
      const initializer = clause.findIndex((token, index) => index > binding && token.value === '=');
      yield clause.slice(binding + 1, initializer < 0 ? undefined : initializer);
    }
    start += clause.length + 1;
  }
}

function shadowAppearanceBindings(items, locals) {
  for (const pattern of localBindingPatterns(items)) {
    for (const name of ['appearance', 'current', 'draft', 'preview', 'selection']) {
      if (mentionsName(pattern, name)) locals.set(name, {});
    }
  }
}

function hasStagedAppearancePreview(locals) {
  const preview = locals.get('preview');
  if (!preview?.constant) return false;
  const expression = withoutParentheses(preview.expression);
  const argument = expression.at(-1);
  if (argument?.value !== '(' || values(withoutParentheses(argument.children)) !== 'current') return false;
  const callee = values(expression.slice(0, -1));
  if (callee !== 'self . appearance' && (callee !== 'appearance' || preview.locals.has('appearance'))) return false;
  const current = preview.locals.get('current');
  if (!current?.constant) return false;
  const selection = values(withoutParentheses(current.expression));
  return selection === 'self . selection' || selection === 'selection' && !current.locals.has('selection');
}

function rebindsCapturedPreview(captureList) {
  if (captureList?.value !== '[') return false;
  for (let start = 0; start < captureList.children.length;) {
    const capture = firstArgument(captureList.children.slice(start));
    const initializer = capture.findIndex(token => token.value === '=');
    if (initializer >= 0 && mentionsName(capture.slice(0, initializer), 'preview')) return true;
    start += capture.length + 1;
  }
  return false;
}

function returnsFromAction(items) {
  if (items[controlStart(items)]?.value === 'return') return true;
  for (const body of resultControlBodies(items)) {
    if (statements(body).some(returnsFromAction)) return true;
  }
  return false;
}

function shadowsActionPreferences(items) {
  const control = items[0].value;
  if (control === 'guard') items = items.slice(0, items.findIndex(token => token.value === 'else'));
  else if (control !== 'let' && control !== 'var') return false;
  return [...localBindingPatterns(items)].some(pattern => {
    const type = pattern.findIndex(token => token.value === ':');
    return mentionsName(pattern.slice(0, type < 0 ? undefined : type), 'preferences');
  });
}

function assignsActionPreferences(items, shadowed) {
  const start = controlStart(items);
  const explicit = values(items.slice(start, start + 3)) === 'self . preferences';
  if (!explicit && (shadowed || items[start]?.value !== 'preferences')) return false;
  let end = start + (explicit ? 3 : 1);
  while ((items[end]?.value === '.' && swiftName.test(items[end + 1]?.value ?? '')) || items[end]?.value === '[') {
    end += items[end].value === '.' ? 2 : 1;
  }
  return items[end]?.value === '=' && items[end + 1]?.value !== '=';
}

function writesActionPreferences(body, shadowed) {
  for (const items of body) {
    if (assignsActionPreferences(items, shadowed)) return true;
    for (const nested of resultControlBodies(items)) {
      if (writesActionPreferences(statements(nested), shadowed)) return true;
    }
    if (items[0].value === 'defer' && items[1]?.value === '{' &&
        writesActionPreferences(statements(items[1].children), shadowed)) return true;
    shadowed ||= shadowsActionPreferences(items);
  }
  return false;
}

function comparesDraftToNil(condition, locals, operator) {
  const equal = condition.findIndex((token, index) => token.value === operator && condition[index + 1]?.value === '=');
  if (equal < 1) return false;
  const left = values(withoutParentheses(condition.slice(0, equal)));
  const right = values(withoutParentheses(condition.slice(equal + 2)));
  const other = left === 'nil' ? right : right === 'nil' ? left : undefined;
  return other === 'self . draft' || other === 'draft' && !locals.has('draft');
}

function appearanceApplyGate(items, type, locals, inherited) {
  if (inherited === false) return false;
  let gate = inherited;
  for (const [index, token] of items.entries()) {
    if (token.value !== '.') continue;
    const modifier = items[index + 1]?.value;
    const disables = modifier === 'disabled';
    if (!disables && modifier !== 'allowsHitTesting') continue;
    const argument = items[index + 2];
    if (argument?.value !== '(') return false;
    const condition = withoutParentheses(argument.children);
    if (values(condition) === (disables ? 'false' : 'true')) continue;
    if ((gate && gate.type !== type) || !comparesDraftToNil(condition, locals, disables ? '=' : '!')) return false;
    gate = {type, disabled: disables || gate?.disabled === true};
  }
  return gate;
}

function rendersAppearanceApply(tail, locals) {
  if (tail[1]?.value !== 'button' || tail[2]?.value !== '(' || !hasStagedAppearancePreview(locals)) return false;
  const args = tail[2].children;
  const action = tail[3]?.value === '{' ? tail[3] : args.find((token, index) =>
    token.value === '{' && args[index - 2]?.value === 'action' && args[index - 1]?.value === ':');
  if (!action || rebindsCapturedPreview(action.children[0])) return false;
  const body = statements(action.children);
  let shadowed = locals.has('preferences');
  for (const [index, items] of body.entries()) {
    if (items[0].value.startsWith('#') || returnsFromAction(items)) return false;
    if (items[0].value === 'defer' && writesActionPreferences([items], shadowed)) return false;
    const binding = items.findIndex(token => token.value === 'let' || token.value === 'var');
    if (binding >= 0) {
      const initializer = items.findIndex((token, index) => index > binding && token.value === '=');
      if (initializer < 0 || mentionsName(items.slice(binding + 1, initializer), 'preview') ||
          items.slice(initializer + 1).some(token => token.value === ',')) return false;
    }
    if (values(items) === 'self . preferences = preview')
      return !writesActionPreferences(body.slice(index + 1), shadowed);
    shadowed ||= shadowsActionPreferences(items);
  }
  return false;
}

function blocksInteraction(items) {
  return items.some((token, index) => {
    if (token.value !== '.') return false;
    const modifier = items[index + 1]?.value;
    if (modifier === 'hidden') return true;
    const argument = items[index + 2];
    if (argument?.value !== '(') return false;
    const value = values(withoutParentheses(argument.children));
    return modifier === 'opacity' && ['0', '0.0'].includes(value) ||
      modifier === 'disabled' && value === 'true' || modifier === 'allowsHitTesting' && value === 'false';
  });
}

export function validateIOSRenderedUi(controls, phone, sources) {
  const { definitions, profile } = describeIOSSharedUi(controls, phone);
  const visible = new Map(definitions.filter(control => !control.gap).map(control => [control.method, control]));
  const appearanceRows = new Map(profile.appearanceRows.map(row => [row.id, row.screen]));
  const appearanceEnums = new Map([
    ['appearance', 'SharedPhoneAppearanceRow'],
    ['customize', 'SharedPhoneCustomizeRow'],
  ]);
  const appearanceLoops = new Map([...appearanceEnums].map(([screen, name]) => [name + ' . allCases', screen]));
  const appearanceCaseScreens = new Map([...visible.values()].filter(control => appearanceRows.has(control.id))
    .map(control => [control.constant, appearanceRows.get(control.id)]));
  const bindingOwners = ['PhoneUi', 'SharedPhoneUiContract'];
  const namespaces = new Map([
    [definitionType, {kind: 'definition', members: new Set([...visible.values()].map(control => control.constant))}],
    ...bindingOwners.map(name => [name, {kind: 'binding', members: new Set(definitions.map(control => control.method))}]),
    ...Array.from(appearanceEnums.values(), name => [name, {kind: 'case', members: new Set(['allCases', 'AllCases'])}]),
  ]);
  for (const [name, screen] of appearanceCaseScreens) namespaces.get(appearanceEnums.get(screen)).members.add(name);
  const appearanceRowEnums = new Map(controls.filter(control => control.shared && appearanceEnums.has(control.screen))
    .map(control => [control.id, appearanceEnums.get(control.screen)]));
  const unavailable = new Map();
  for (const { constant, gap, id, method } of definitions) {
    if (!gap) continue;
    unavailable.set(definitionType + '.' + constant, 'Hidden iPhone UI definition ' + id + ' is used');
    for (const owner of bindingOwners) unavailable.set(owner + '.' + method, 'Hidden iPhone UI binding ' + id + ' is used');
    const enumName = appearanceRowEnums.get(id);
    if (enumName) {
      const member = enumName + '.' + constant;
      unavailable.set(member, 'Unknown iPhone UI case ' + member);
    }
  }
  const offsets = [...visible.values()].filter(control => control.kind === 'number' && control.id.startsWith('offsets.'));
  const missing = new Set([...visible.values()].map(control => control.id));
  const types = declarations(sources, {unavailable, namespaces});
  const visited = new Map();

  function binding(items, locals) {
    if (values(items.slice(0, 2)) === 'PhoneUi .' && items[3]?.value === '(') {
      const control = visible.get(items[2].value);
      if (control) return { control, tail: items.slice(4) };
    }
    const alias = locals.get(items[0]?.value)?.control;
    return alias ? { control: alias, tail: items.slice(1) } : {};
  }

  function renderType(name, group = {}, content, applyGate) {
    const type = types.get(name);
    if (!type) return false;
    const builder = type.builder && content;
    const key = builder ? content.tokens : name;
    const scope = [group.screen, group.caseName, applyGate?.disabled].join(':');
    if (!visited.has(key)) visited.set(key, new Map());
    const scopes = visited.get(key);
    if (!scopes.has(scope)) scopes.set(scope, new Set());
    const gates = scopes.get(scope);
    const gateOwner = applyGate?.type ?? applyGate;
    if (gates.has(gateOwner)) return false;
    gates.add(gateOwner);
    const locals = new Map();
    if (builder) locals.set(type.builder, { content });
    return block(type.body, type, locals, { screen: group.screen, caseName: group.caseName }, applyGate);
  }

  function expression(items, type, locals, group, inheritedGate) {
    const name = items[0]?.value;
    if (!name || blocksInteraction(items)) return false;
    const applyGate = appearanceApplyGate(items, type, locals, inheritedGate);
    const { control, tail } = binding(items, locals);
    const method = tail?.[1]?.value;
    const renders = control && tail[0]?.value === '.' && tail[2]?.value === '(' && renderers[control.kind]?.has(method);
    let interactive = renders && (control.id !== 'appearance.apply' ||
      applyGate?.type === type && applyGate.disabled && rendersAppearanceApply(tail, locals)) &&
      (method !== 'identify' || expression(firstArgument(tail[2].children), type, locals, group, applyGate));
    if (interactive && (!appearanceRows.has(control.id) ||
        appearanceRows.get(control.id) === group.screen && control.constant === group.caseName))
      missing.delete(control.id);
    const offsetRow = group.offsetIndex && values(items.slice(0, 4)) === 'PhoneUi . offsets [' &&
        values(items[3].children) === group.offsetIndex && values(items.slice(4, 9)) === '. control . minute (';
    if (offsetRow) {
      for (const offset of offsets) missing.delete(offset.id);
      interactive = true;
    }
    const suppliedContent = types.get(name)?.builder && items[2]?.value === '{' && items[1]?.value === '('
      ? { tokens: items[2].children, type, locals: new Map(locals), group }
      : undefined;
    if (items[1]?.value === '(' || items[1]?.value === '{')
      interactive = renderType(name, group, suppliedContent, applyGate) || interactive;
    const content = locals.get(name)?.content;
    if (content && items.length === 2 && items[1].value === '(' && !items[1].children.length)
      return block(content.tokens, content.type, content.locals, content.group, applyGate);
    const helper = type.helpers.get(name);
    if (helper && items[1]?.value === '(') {
      const first = firstArgument(items[1].children);
      const argument = binding(first, locals);
      const parameters = new Map();
      if (helper.parameter && argument.control) parameters.set(helper.parameter, { control: argument.control });
      const selector = values(first) === group.selector ? helper.parameter : undefined;
      return block(helper.body, type, parameters, { ...group, selector }, applyGate);
    }
    if (items.length === 1 && locals.get(name)?.expression) {
      const item = locals.get(name);
      return expression(item.expression, type, item.locals, group, applyGate);
    }
    if (!renders && !containers.has(name) && !types.has(name) && name !== 'Button') return interactive;
    interactive = interactive || name === 'Button' || name === 'NavigationLink';
    const direct = containers.has(name) || renders && ['disclosure', 'link', 'picker'].includes(method);
    const renderDot = renders ? items.length - tail.length : -1;
    const loop = name === 'ForEach' ? items[1]?.children : null;
    const iterable = loop ? values(firstArgument(loop)) : '';
    if (loop?.[0]?.value === '[' && !loop[0].children.length) return false;
    let pending = direct;
    for (let i = 1; i < items.length; i++) {
      const token = items[i];
      if (token.value === '.') pending = i === renderDot && direct || modifiers.has(items[i + 1]?.value);
      if (token.value === '{' && pending) {
        const selector = token.children[0]?.value;
        const appearance = appearanceLoops.get(iterable);
        const next = appearance ? { screen: appearance, selector } :
          iterable === 'PhoneUi . offsets . indices' ? { offsetIndex: selector } :
          loop ? {} : group;
        interactive = block(token.children, type, locals, next, applyGate) || interactive;
        pending = false;
      }
    }
    return interactive;
  }

  function appearanceCases(tokens, type, locals, screen, applyGate) {
    let live = false;
    for (let start = 0; start < tokens.length;) {
      const next = tokens.findIndex((token, index) => index > start && ['case', 'default'].includes(token.value));
      const end = next < 0 ? tokens.length : next;
      if (tokens[start].value === 'case') {
        const enumName = appearanceEnums.get(screen);
        let pattern = start + 1;
        const cases = [];
        let separator;
        do {
          if (tokens[pattern]?.value === enumName) pattern++;
          if (tokens[pattern]?.value !== '.') break;
          const member = tokens[pattern + 1];
          const caseName = member?.value;
          if (appearanceCaseScreens.get(caseName) !== screen)
            throw new Error('Unknown iPhone UI case ' + enumName + '.' + caseName +
              ' in ' + type.fileName + ':' + (member?.line ?? tokens[start].line));
          cases.push(caseName);
          separator = pattern + 2;
          pattern = separator + 1;
        } while (tokens[separator]?.value === ',');
        if (cases.length === 1 && tokens[separator]?.value === ':')
          live = block(tokens.slice(separator + 1, end), type, locals, { screen, caseName: cases[0] }, applyGate) || live;
      }
      start = end;
    }
    return live;
  }

  function block(tokens, type, inherited, group, applyGate) {
    const locals = new Map(inherited);
    const parameterEnd = tokens.findIndex(token => token.value === 'in');
    if (parameterEnd >= 0 && tokens.slice(0, parameterEnd).every(token => /^[\w$,]+$/.test(token.value)))
      tokens = tokens.slice(parameterEnd + 1);
    const body = statements(tokens);
    if (localFunctionDeclarations(body).some(items => items[1].value === 'appearance')) locals.set('appearance', {});
    let live = false, conditional = 0;
    for (const items of body) {
      const name = items[0].value;
      if (name === '#if') { conditional++; continue; }
      if (name === '#endif') { conditional--; continue; }
      if (conditional) continue;
      if (name === 'let' || name === 'var') {
        const equal = items.findIndex(token => token.value === '=');
        const previous = new Map(locals);
        shadowAppearanceBindings(items, locals);
        if (equal >= 0 && swiftName.test(items[1]?.value ?? '')) locals.set(items[1].value, {
          expression: items.slice(equal + 1), locals: previous, constant: name === 'let',
          control: binding(items.slice(equal + 1), previous).control,
        });
      } else if (name === 'guard') {
        const alternative = items.findIndex(token => token.value === 'else');
        if (alternative >= 0) shadowAppearanceBindings(items.slice(0, alternative), locals);
      } else if (name === 'switch') {
        const body = items.at(-1);
        if (body.value === '{') {
          const selector = values(items.slice(1, -1));
          live = (group.selector && selector === group.selector
            ? appearanceCases(body.children, type, locals, group.screen, applyGate)
            : block(body.children, type, locals, {}, applyGate)) || live;
        }
      } else if (name === 'if' || name === 'else') {
        let start = 0, guaranteed = false;
        for (let i = 1; i < items.length; i++) {
          const token = items[i];
          if (token.value !== '{') continue;
          const clause = items.slice(start, i).filter(item => item.value !== 'else');
          const condition = clause[0]?.value === 'if' ? clause.slice(1) : [];
          const literal = values(condition.length === 1 && condition[0].value === '(' ? condition[0].children : condition);
          if (!guaranteed && literal !== 'false') {
            live = block(token.children, type, locals, literal === 'true' ? group : {}, applyGate) || live;
          }
          guaranteed ||= literal === 'true';
          start = i + 1;
        }
      } else {
        live = expression(name === 'return' ? items.slice(1) : items, type, locals, group, applyGate) || live;
        if (name === 'return') break;
      }
    }
    return live;
  }

  for (const [name, type] of types) if (type.root) renderType(name);
  if (missing.size) throw new Error('Missing iPhone SwiftUI renderers: ' + [...missing].join(', '));
}
