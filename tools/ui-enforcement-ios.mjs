import { phoneUnavailable, resolvePhoneUi } from './phone-ui-profile.mjs';
import { sharedUiMethodName } from './ui-contract.mjs';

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
  const unavailable = new Map(phoneUnavailable(phone, 'ios').map(entry => [entry.id, entry]));
  const storage = new Map(phone.storage.map(binding => [binding.id, binding.storageId]));
  const options = new Map([...profile.controls, ...profile.actions].filter(control => Array.isArray(control.choices))
    .map(control => [control.id, control.choices]));
  const definitions = controls.map(control => {
    const { id, kind, label } = control;
    const type = kind === 'toggle' && id === 'radio.playback' ? 'PhoneLiveToggleBinding' : bindingTypes[kind];
    const method = sharedUiMethodName(id);
    return { id, kind, unavailable: unavailable.get(id), type, method, label, constant: method[4].toLowerCase() + method.slice(5),
      storageId: storage.get(id) ?? id };
  });
  return { profile, options, definitions };
}

export function renderIOSSharedUi(controls, phone) {
  const { profile, options, definitions } = describeIOSSharedUi(controls, phone);
  const visible = definitions.filter(control => !control.unavailable);
  const hidden = definitions.filter(control => control.unavailable);
  const constants = new Map(visible.map(control => [control.id, control.constant]));
  const offsets = visible.filter(control => control.id.startsWith('offsets.') && control.kind === 'number');
  return [
    '// Generated from the shared UI and phone profiles by tools/catalogs.mjs. Do not edit.',
    'protocol SharedPhoneUiContract {',
    ...definitions.map(({ method, type, unavailable }) =>
      '    static func ' + method + '() -> ' + (unavailable ? 'HiddenPhoneUiBinding<' + type + '>' : type)),
    '}',
    '',
    'extension SharedPhoneUiContract {',
    ...hidden.map(({ id, method, type, unavailable }) =>
      '    static func ' + method + '() -> HiddenPhoneUiBinding<' + type + '> {\n' +
      '        HiddenPhoneUiBinding(id: ' + swiftString(id) + ', state: ' +
        swiftString(unavailable.state === 'excluded' ? 'product-hidden' : unavailable.state) + ',\n' +
      '                             reason: ' + swiftString(unavailable.reason) + ')\n' +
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
      ...profile.appearanceRows.filter(row => row.screen === screen).map(row => '    case ' + constants.get(row.id)),
      '}',
      '',
    ]),
  ].join('\n');
}
