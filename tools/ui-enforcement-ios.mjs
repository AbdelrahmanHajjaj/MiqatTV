import { resolvePhoneUi, sharedUiMethodName } from './ui-contract.mjs';

const bindingTypes = {
  action: 'PhoneActionBinding',
  choice: 'PhoneChoiceBinding',
  number: 'PhoneNumberBinding',
  toggle: 'PhoneToggleBinding',
};

const swiftString = value => '"' + value.replaceAll('\\', '\\\\').replaceAll('"', '\\"')
  .replaceAll('\t', '\\t').replaceAll('\r', '\\r').replaceAll('\n', '\\n') + '"';

export function describeIOSSharedUi(controls, phone) {
  const profile = resolvePhoneUi(controls, phone, 'ios');
  const gaps = new Map([...phone.shared.filter(binding => binding.state), ...(phone.iosGaps ?? [])]
    .map(gap => [gap.id, gap]));
  const storage = new Map(phone.shared.map(binding => [binding.id, binding.storageId]));
  const options = new Map([...profile.controls, ...profile.actions].filter(control => Array.isArray(control.choices))
    .map(control => [control.id, control.choices]));
  const definitions = controls.filter(control => control.shared).map(control => {
    const { id, kind, label } = control;
    const gap = gaps.get(id);
    const type = kind === 'toggle' && id === 'radio.playback' ? 'PhoneLiveToggleBinding' : bindingTypes[kind];
    const method = sharedUiMethodName(id);
    return { id, kind, gap, type, method, label, constant: method[4].toLowerCase() + method.slice(5),
      storageId: storage.get(id) ?? id };
  });
  return { profile, options, definitions };
}

export function renderIOSSharedUi(controls, phone) {
  const { profile, options, definitions } = describeIOSSharedUi(controls, phone);
  const visible = definitions.filter(control => !control.gap);
  const hidden = definitions.filter(control => control.gap);
  const rows = new Map(profile.appearanceRows.map(row => [row.id, row.screen]));
  const appearance = visible.filter(control => rows.has(control.id));
  const offsets = visible.filter(control => control.id.startsWith('offsets.') && control.kind === 'number');
  return [
    '// Generated from the shared UI and phone profiles by tools/catalogs.mjs. Do not edit.',
    'protocol SharedPhoneUiContract {',
    ...definitions.map(({ method, type, gap }) =>
      '    static func ' + method + '() -> ' + (gap ? 'HiddenPhoneUiBinding<' + type + '>' : type)),
    '}',
    '',
    'extension SharedPhoneUiContract {',
    ...hidden.map(({ id, method, type, gap }) =>
      '    static func ' + method + '() -> HiddenPhoneUiBinding<' + type + '> {\n' +
      '        HiddenPhoneUiBinding(id: ' + swiftString(id) + ', state: ' + swiftString(gap.state) + ',\n' +
      '                             reason: ' + swiftString(gap.reason) + ')\n' +
      '    }'),
    '    static var offsets: [(prayer: Int, control: PhoneNumberBinding)] {',
    '        [' + offsets.map(control => '(' + control.label.split(':')[1] + ', ' + control.method + '())').join(', ') + ']',
    '    }',
    '}',
    '',
    'enum SharedPhoneUiDefinition {',
    ...visible.map(({ id, constant, label, storageId }) => {
      const choices = options.get(storageId);
      return '    static let ' + constant + ' = PhoneUiDefinition(id: ' + swiftString(id) +
        ', label: ' + swiftString(label) + (id === storageId ? '' : ', storageId: ' + swiftString(storageId)) +
        (choices ? ',\n        choices: [' + choices.map(swiftString).join(', ') + ']' : '') + ')';
    }),
    '}',
    '',
    ...[['appearance', 'SharedPhoneAppearanceRow'], ['customize', 'SharedPhoneCustomizeRow']].flatMap(([screen, name]) => [
      'enum ' + name + ': CaseIterable, Hashable {',
      ...appearance.filter(control => rows.get(control.id) === screen).map(({ constant }) => '    case ' + constant),
      '}',
      '',
    ]),
  ].join('\n');
}
