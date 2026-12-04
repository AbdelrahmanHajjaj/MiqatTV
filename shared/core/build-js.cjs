const path = require('node:path');
const { execFileSync } = require('node:child_process');

const root = path.resolve(__dirname, '../..');
execFileSync(process.execPath, [path.join(root, 'tools/ui-contract.mjs')], {cwd: root, stdio: 'inherit'});
execFileSync(process.execPath, [path.join(root, 'tools/catalogs.mjs'), '--check-reference'], {cwd: root, stdio: 'inherit'});
const task = 'compileProductionExecutableKotlinJs';
if (process.platform === 'win32') {
  const command = `""${path.join(root, 'gradlew.bat')}" -p shared/core ${task} --no-daemon"`;
  execFileSync('cmd.exe', ['/d', '/s', '/c', command], {cwd: root, stdio: 'inherit', windowsHide: true, windowsVerbatimArguments: true});
} else {
  execFileSync('sh', [path.join(root, 'gradlew'), '-p', 'shared/core', task, '--no-daemon'], {cwd: root, stdio: 'inherit'});
}
