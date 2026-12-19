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
const renderers = {
  action: new Set(['button', 'disclosure', 'link', 'identify']),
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
        advance(quote[0].length);
        while (offset < source.length) {
          if (source.startsWith(close, offset)) { advance(close.length); break; }
          if (source.startsWith(escape, offset)) {
            advance(escape.length);
            if (source[offset] === '(') { advance(1); tokens(')'); }
            else advance(1);
          } else advance(1);
        }
        result.push({ value: 'literal', line: start, end: line });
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
      advance(value.length);
      result.push({ value, line: start, end: line });
    }
    if (end) throw new Error('Cannot read iPhone SwiftUI source: missing ' + end);
    return result;
  }
  return tokens();
}

function declarations(sources) {
  const types = new Map();
  for (const source of sources.values()) {
    const file = tokenize(source);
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
      const type = { root, helpers: new Map() };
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

function statements(tokens) {
  const result = [];
  let statement = [];
  for (const token of tokens) {
    const previous = statement.at(-1);
    if (token.value === ';' || previous && token.line > previous.end
        && !['.', '{', 'else', '?', ':'].includes(token.value)
        && !['.', '=', '&&', '||', '?'].includes(previous.value)) {
      result.push(statement);
      statement = [];
    }
    if (token.value === ':' && ['case', 'default'].includes(statement[0]?.value)) statement = [];
    else if (token.value !== ';') statement.push(token);
  }
  return [...result, statement].filter(items => items.length);
}

export function validateIOSRenderedUi(controls, phone, sources) {
  const { definitions, profile } = describeIOSSharedUi(controls, phone);
  const visible = new Map(definitions.filter(control => !control.unavailable).map(control => [control.method, control]));
  const appearanceRows = new Map(profile.appearanceRows.map(row => [row.id, row.screen]));
  const appearanceLoops = new Map([
    ['SharedPhoneAppearanceRow . allCases', 'appearance'],
    ['SharedPhoneCustomizeRow . allCases', 'customize'],
  ]);
  const offsets = [...visible.values()].filter(control => control.kind === 'number' && control.id.startsWith('offsets.'));
  const missing = new Set([...visible.values()].map(control => control.id));
  const types = declarations(sources);
  const visited = new Map();

  function binding(items, locals) {
    if (values(items.slice(0, 2)) === 'PhoneUi .' && items[3]?.value === '(') {
      const control = visible.get(items[2].value);
      if (control) return { control, tail: items.slice(4) };
    }
    const alias = locals.get(items[0]?.value)?.control;
    return alias ? { control: alias, tail: items.slice(1) } : {};
  }

  function renderType(name, group = {}, content) {
    const type = types.get(name);
    if (!type) return false;
    const builder = type.builder && content;
    const key = builder ? content.tokens : name;
    const scope = [group.screen, group.caseName].join(':');
    if (!visited.has(key)) visited.set(key, new Set());
    const scopes = visited.get(key);
    if (scopes.has(scope)) return false;
    scopes.add(scope);
    const locals = new Map();
    if (builder) locals.set(type.builder, { content });
    return block(type.body, type, locals, { screen: group.screen, caseName: group.caseName });
  }

  function expression(items, type, locals, group) {
    const name = items[0]?.value;
    if (!name || items.some((token, index) => token.value === '.' &&
        (items[index + 1]?.value === 'hidden' || values(items.slice(index + 1, index + 3)) === 'opacity (' &&
          ['0', '0.0'].includes(values(items[index + 2].children))))) return false;
    const { control, tail } = binding(items, locals);
    const method = tail?.[1]?.value;
    const renders = control && tail[0]?.value === '.' && tail[2]?.value === '(' && renderers[control.kind]?.has(method);
    let interactive = renders && (method !== 'identify' ||
      expression(firstArgument(tail[2].children), type, locals, group));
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
      interactive = renderType(name, group, suppliedContent) || interactive;
    const content = locals.get(name)?.content;
    if (content && items.length === 2 && items[1].value === '(' && !items[1].children.length)
      return block(content.tokens, content.type, content.locals, content.group);
    const helper = type.helpers.get(name);
    if (helper && items[1]?.value === '(') {
      const first = firstArgument(items[1].children);
      const argument = binding(first, locals);
      const parameters = new Map();
      if (helper.parameter && argument.control) parameters.set(helper.parameter, { control: argument.control });
      const selector = values(first) === group.selector ? helper.parameter : undefined;
      return block(helper.body, type, parameters, { ...group, selector });
    }
    if (items.length === 1 && locals.get(name)?.expression) {
      const item = locals.get(name);
      return expression(item.expression, type, item.locals, group);
    }
    if (!renders && !containers.has(name) && !types.has(name) && name !== 'Button' && name !== 'ShareLink') return interactive;
    interactive = interactive || name === 'Button' || name === 'NavigationLink' || name === 'ShareLink';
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
        interactive = block(token.children, type, locals, next) || interactive;
        pending = false;
      }
    }
    return interactive;
  }

  function appearanceCases(tokens, type, locals, screen) {
    let live = false;
    for (let start = 0; start < tokens.length;) {
      const next = tokens.findIndex((token, index) => index > start && ['case', 'default'].includes(token.value));
      const end = next < 0 ? tokens.length : next;
      if (tokens[start].value === 'case' && tokens[start + 1]?.value === '.' && tokens[start + 3]?.value === ':') {
        const caseName = tokens[start + 2].value;
        live = block(tokens.slice(start + 4, end), type, locals, { screen, caseName }) || live;
      }
      start = end;
    }
    return live;
  }

  function block(tokens, type, inherited, group) {
    const locals = new Map(inherited);
    const parameterEnd = tokens.findIndex(token => token.value === 'in');
    if (parameterEnd >= 0 && tokens.slice(0, parameterEnd).every(token => /^[\w$,]+$/.test(token.value)))
      tokens = tokens.slice(parameterEnd + 1);
    let live = false, conditional = 0;
    for (const items of statements(tokens)) {
      const name = items[0].value;
      if (name === '#if') { conditional++; continue; }
      if (name === '#endif') { conditional--; continue; }
      if (conditional) continue;
      if (name === 'let' || name === 'var') {
        const equal = items.findIndex(token => token.value === '=');
        if (equal >= 0) locals.set(items[1].value, {
          expression: items.slice(equal + 1), locals: new Map(locals),
          control: binding(items.slice(equal + 1), locals).control,
        });
      } else if (name === 'switch') {
        const body = items.at(-1);
        if (body.value === '{') {
          const selector = values(items.slice(1, -1));
          live = (group.selector && selector === group.selector
            ? appearanceCases(body.children, type, locals, group.screen)
            : block(body.children, type, locals, {})) || live;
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
            live = block(token.children, type, locals, literal === 'true' ? group : {}) || live;
          }
          guaranteed ||= literal === 'true';
          start = i + 1;
        }
      } else {
        live = expression(name === 'return' ? items.slice(1) : items, type, locals, group) || live;
        if (name === 'return') break;
      }
    }
    return live;
  }

  for (const [name, type] of types) if (type.root) renderType(name);
  if (missing.size) throw new Error('Missing iPhone SwiftUI renderers: ' + [...missing].join(', '));
}
