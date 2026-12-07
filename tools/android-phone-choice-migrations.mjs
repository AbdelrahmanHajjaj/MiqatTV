export const androidPhoneChoiceMigrationsPath = 'shared/data/android-phone-choice-migrations.json';

export function isPhoneSettingsVersion(version) {
  return Number.isInteger(version) && version >= 1 && version <= 0x7fffffff;
}

export function isAndroidLegacyVoiceAlias(id, value) {
  return value === 'alafasy' && id.endsWith('.voice');
}

export function validateAndroidPhoneChoiceMigrations(migrations, currentVersion) {
  if (!isPhoneSettingsVersion(currentVersion)) throw new Error('Invalid phone settings version');
  if (!Array.isArray(migrations)) throw new Error('Invalid Android phone choice migrations');
  let previousVersion = 2;
  const seen = new Set();
  for (const migration of migrations) {
    if (!migration || typeof migration !== 'object' || Object.keys(migration).length !== 4 ||
        !['version', 'id', 'from', 'to'].every(key => Object.hasOwn(migration, key)))
      throw new Error('Invalid Android phone choice migration fields');
    const {version, id, from, to} = migration;
    if (!Number.isInteger(version) || version < previousVersion || version > currentVersion)
      throw new Error('Invalid Android phone choice migration version: ' + version);
    if (typeof id !== 'string' || !/^[a-z][a-z0-9-]*(?:\.[a-z][a-z0-9-]*)+$/.test(id) ||
        typeof from !== 'string' || !from || typeof to !== 'string' || !to || from === to)
      throw new Error('Invalid Android phone choice migration');
    if (isAndroidLegacyVoiceAlias(id, to))
      throw new Error('Android phone choice migration cannot target a legacy alias: ' + id + ' (' + to + ')');
    const key = JSON.stringify([version, id, from]);
    if (seen.has(key)) throw new Error('Duplicate Android phone choice migration: ' + id + ' at ' + version);
    seen.add(key);
    previousVersion = version;
  }
  return migrations;
}

export function migrateAndroidPhoneChoice(migrations, id, value, savedVersion, currentVersion) {
  if (!isPhoneSettingsVersion(savedVersion) || savedVersion > currentVersion)
    throw new Error('Invalid saved Android phone settings version');
  let appliedVersion = savedVersion;
  for (const migration of validateAndroidPhoneChoiceMigrations(migrations, currentVersion)) {
    if (migration.version > appliedVersion && migration.id === id && migration.from === value) {
      value = migration.to;
      appliedVersion = migration.version;
    }
  }
  return value;
}
