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
