import {sharedUiMethodName, validateUiGaps} from './ui-contract.mjs';

const types = {choice: 'Choice', toggle: 'Toggle', number: 'NumberControl', action: 'Action'};
const header = 'package tv.miqat.ui;\n\nimport tv.miqat.ui.AndroidUiBinding.*;\n\n';

export function renderAndroidBindings(controls, gaps, states) {
  const shared = controls.filter(control => control.shared);
  validateUiGaps(gaps, shared, states);
  const methods = shared.map(({id, kind}) =>
    '    AndroidUiBinding ' + sharedUiMethodName(id) + '(' + types[kind] + ' control);');
  const cases = shared.map(({id, kind}) =>
    '            case ' + JSON.stringify(id) + ' -> ' + sharedUiMethodName(id) + '(new ' + types[kind] + '(id));');
  const contract = header + 'public interface SharedUiBindings {\n' + methods.join('\n') +
    '\n\n    default AndroidUiBinding binding(String id) {\n        return switch (id) {\n' + cases.join('\n') +
    '\n            default -> throw new IllegalArgumentException("Unknown shared UI control " + id);\n        };\n    }\n}\n';
  const stubs = gaps.map(({id, state, reason}) => {
    const control = shared.find(definition => definition.id === id);
    return '    @Override public final AndroidUiBinding ' + sharedUiMethodName(id) + '(' + types[control.kind] +
      ' control) {\n        return control.hidden(' + JSON.stringify(state) + ', ' + JSON.stringify(reason) + ');\n    }';
  });
  return [
    ['SharedUiBindings.java', contract],
    ['DeclaredUiGaps.java', header + 'public abstract class DeclaredUiGaps implements SharedUiBindings {\n' +
      stubs.join('\n\n') + '\n}\n'],
  ];
}
