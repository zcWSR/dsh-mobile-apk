// Executed by the installed guest Node, inside a single DroidDeck "native" call.
const fs = require('node:fs');
const path = require('node:path');
const net = require('node:net');
const {spawn, spawnSync} = require('node:child_process');
const {setTimeout: sleep} = require('node:timers/promises');
let port = 3080;
const workspace = '/root/Storage/Documents/deepseek-harness/default-workspace';
const androidPath = '/storage/emulated/0/Documents/deepseek-harness/default-workspace';
const install = path.resolve(path.dirname(process.argv[1]), '../lib/node_modules/@deepseek-ai/dsh');
const entry = path.join(install, 'lib/bin.js');
const stateDir = '/root/.local/state/dsh-deck-client';
const record = path.join(stateDir, 'current.json');
const report = {};
let checking = 'STATE';
function failure(code, message) {
  return Object.assign(new Error(message), {check:code});
}
process.umask(0o077);

function sameDirectory(a, b) {
  const x = fs.statSync(a, {bigint:true}), y = fs.statSync(b, {bigint:true});
  return x.isDirectory() && y.isDirectory() && x.dev === y.dev && x.ino === y.ino;
}
function identity(pid, targetPort = port) {
  if (!Number.isSafeInteger(pid) || pid <= 1) return null;
  try {
    const base = '/proc/' + pid;
    const argv = fs.readFileSync(base + '/cmdline','utf8').split('\0');
    if (!argv.includes(entry) || !argv.includes('web') || !argv.includes(String(targetPort))) return null;
    const stat = fs.readFileSync(base + '/stat','utf8');
    return stat.slice(stat.lastIndexOf(')') + 2).split(' ')[19];
  } catch { return null; }
}
function previous() {
  try {
    const p = JSON.parse(fs.readFileSync(record, 'utf8'));
    if (p.start && identity(p.pid) === p.start && p.log === path.join(stateDir, p.id + '.log') && /^[a-f0-9-]{36}$/.test(p.id)) return p;
  } catch {}
  return null;
}
function occupied() {
  return new Promise(resolve => {
    const s = net.connect(port, '127.0.0.1');
    s.once('connect', () => { s.destroy(); resolve(true); });
    s.once('error', () => resolve(false));
  });
}
async function workerPwd() {
  const base = path.join(install, 'node_modules/@deepseek-ai');
  const ctx = new (require(base + '/cordis').Context)();
  const plugin = n => require(base + '/dsh-' + n).default;
  try {
    for (const n of ['session-projection','fs-local','subprocess-local','sandbox-local','bash-local'])
      await ctx.plugin(plugin(n), {});
    // Ephemeral diagnostic context, fixed pwd command. No user session settings are written.
    await ctx.plugin(plugin('sandbox-policy'), {mode:'danger-full-access'});
    await ctx.plugin(plugin('ptc-runtime-node'), {executionMode:'per-call'});
    const result = await ctx.ptcRuntime.run(ctx.ptcRuntime.resolve({
      cwd:workspace, program:'return await tools.pwd({})',
      bindings:[{global:'tools',functions:{pwd:async () => {
        const handle = await ctx.shell.execute(ctx.shell.resolve({command:'pwd -P',workdir:workspace}));
        const out = await handle.result();
        if (out.exitCode !== 0) throw Error('pwd exit ' + out.exitCode);
        return out.stdout.text.trim();
      }}}]
    }));
    if (result.error || typeof result.value !== 'string' || !sameDirectory(result.value, androidPath))
      throw Error('worker 未返回对应 Android 工作区的 pwd');
    return result.value;
  } finally { await ctx.fiber.dispose(); }
}
// Only attach to instances recorded by the installed launchers. Their owner retains stop authority.
function externalInstance() {
  const probeDir = '/root/.local/state/dsh-webview-probe';
  const hostDir = '/data/data/com.droiddeck.launcher/files/dsh-service';
  const candidates = [];
  try {
    candidates.push({pid:Number(fs.readFileSync(hostDir+'/pid','utf8')),
      start:fs.readFileSync(hostDir+'/start-time','utf8').trim(),port:3080,log:hostDir+'/web.log'});
  } catch {}
  try {
    const probe = JSON.parse(fs.readFileSync(probeDir+'/current.json','utf8'));
    if (/^[a-f0-9-]{36}$/.test(probe.id) && probe.log===path.join(probeDir,probe.id+'.log'))
      candidates.push({...probe,port:3081});
  } catch {}
  const live=candidates.filter(p=>p.start && identity(p.pid,p.port)===p.start);
  if(live.length>1) throw failure('CONFLICT', '多个 DSH 实例正在使用原数据目录，请先保留一个');
  return live[0];
}
async function main() {
  fs.mkdirSync(stateDir, {recursive:true});
  if (process.argv[2] === 'pair') {
    const file = path.join(stateDir, 'display-endpoint.json');
    const temp = file + '.tmp-' + process.pid;
    fs.writeFileSync(temp, JSON.stringify(displayEndpoint), {mode:0o600});
    fs.renameSync(temp, file);
    report.paired = true;
    return;
  }
  let p = previous();
  if (process.argv[2] === 'stop') {
    if (p) {
      process.kill(p.pid, 'SIGTERM');
      for (let i=0; i<50 && identity(p.pid)===p.start; i++) await sleep(100);
      if (identity(p.pid)===p.start) throw Error('实例还在退出');
    }
    report.service = p ? '测试实例已停止' : '没有可识别的测试实例';
    return;
  }
  const binds = process.env.DDNATV_BINDS || '';
  const external=externalInstance();
  if (p && external) throw failure('CONFLICT', '检测到另外一个活动实例，请先检查当前会话');
  if (!p && external) { p=external; port=p.port; report.external=true; }
  report.port=port;
  if (process.argv[2] === 'status' && !p) throw failure('INSTANCE', '未发现同一 DSH 实例');
  if (!report.external && p && p.binds !== binds) throw failure('BINDS', '运行环境映射已变化');
  if (process.argv[2] === 'start') {
    checking = 'DSH_INSTALL';
    fs.accessSync(entry, fs.constants.R_OK);
    const dshVersion = require(path.join(install,'package.json')).version;
    checking = 'WORKSPACE';
    if (!sameDirectory(workspace,androidPath)) throw Error('原工作区映射不可用');
    checking = 'SHM';
    fs.accessSync('/dev/shm',fs.constants.W_OK);
    checking = 'WORKER';
    report.worker = await workerPwd();
    report.runtime = {node:process.version, architecture:process.arch, dsh:dshVersion,
      workspace:report.worker, distribution:fs.readFileSync('/etc/os-release','utf8').match(/^PRETTY_NAME="?([^"\n]+)/m)?.[1] || 'Linux'};
    checking = 'PLUGINS';
    installEnvironmentTab(process.env.DSH_HOME, settingsTabSource);
    adaptMobileSettings(process.env.DSH_HOME);
  }
  checking = 'START';
  if (!p) {
    for (const candidate of [3080,3081]) {
      port=candidate;
      if(await occupied()) throw failure('PORT', 'DSH 端口 '+port+' 已被未确认身份的服务占用');
    }
    port=3080;
    if (process.argv[2] !== 'start') throw Error('请重新打开引导以启动 DSH');
    const id = require('node:crypto').randomUUID(), log = path.join(stateDir,id + '.log');
    const fd = fs.openSync(log, 'wx', 0o600);
    let child;
    try {
      child = spawn(process.argv[1], [entry,'web','--no-open','--host','127.0.0.1','--port',String(port)], {
        detached:true, cwd:workspace, stdio:['ignore',fd,fd]
      });
      await new Promise((resolve,reject) => { child.once('spawn',resolve); child.once('error',reject); });
      child.unref();
    } finally { fs.closeSync(fd); }
    let start;
    for(let i=0; i<25 && !start; i++) {start = identity(child.pid); if (!start) await sleep(40);}
    if (!start) throw failure('INSTANCE', '无法核实新 DSH 子进程的身份');
    p = {pid:child.pid,start,id,log,binds};
    fs.writeFileSync(record+'.'+id,JSON.stringify(p)); fs.renameSync(record+'.'+id,record);
    report.service = 'started';
  } else report.service = report.external ? 'external' : 'reused';
  checking = 'READY';
  report.pid = p.pid;
  for (let n=0;n<120;n++) {
    if (identity(p.pid)!==p.start) throw failure('EXITED', 'DSH 在就绪前退出');
    const token = fs.readFileSync(p.log,'utf8').match(/http:\/\/127\.0\.0\.1:(?:3080|3081)\/\?token=[A-Za-z0-9_-]+/);
    if (token && new URL(token[0]).port===String(port) && await occupied()) { report.url = token[0]; return; }
    await sleep(150);
  }
  throw failure('READY', '等待 DSH 链接超时，可重试');
}
main().catch(e => {report.errorCode=e.check || checking;report.error=String(e.message || e).slice(0,250);}).finally(() => console.log(JSON.stringify(report)));
