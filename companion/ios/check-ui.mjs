import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { renderIOSSharedUi } from '../../tools/ui-enforcement-ios.mjs';
import { readIOSSwiftSources, validateIOSRenderedUi } from '../../tools/validate-ios-rendered-ui.mjs';

const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');
const definitions = JSON.parse(read('../../shared/data/ui-contract.json'));
const profile = JSON.parse(read('../../shared/data/phone-ui-contract.json'));
const generated = read('./Sources/SharedPhoneUiContract.swift').replaceAll('\r\n', '\n');
if (generated !== renderIOSSharedUi(definitions, profile)) {
  throw new Error('iPhone shared UI bindings are stale. Run node tools/catalogs.mjs.');
}
const sources = readIOSSwiftSources(fileURLToPath(new URL('./Sources', import.meta.url)));
validateIOSRenderedUi(definitions, profile, sources);
const preferences = sources.get('PhoneData.swift');
for (const [field, type] of [['savedHomeCountdown', 'String'], ['savedHomePosition', 'String'], ['savedMihrabOpacity', 'Int']]) {
  if (!preferences.includes('private var ' + field + ': ' + type + '?') || !preferences.includes('get { ' + field + ' ??'))
    throw new Error('Changed optional Codable home setting: ' + field);
}
if (preferences.includes('PhoneUi.bind') ||
    !preferences.includes('PhoneData.savedChoices["appearance.countdown"]?.contains(homeCountdown)') ||
    !preferences.includes('PhoneData.savedChoices["appearance.position"]?.contains(homePosition)'))
  throw new Error('iPhone saved home settings must validate against storage');
if (!preferences.includes('JSONDecoder().decode(PhonePreferences.self, from: data)') ||
    !preferences.includes('try Self.write(value, to: Self.file)') || !preferences.includes('JSONEncoder().encode(value)'))
  throw new Error('iPhone preference reads and writes must preserve the Codable record');
