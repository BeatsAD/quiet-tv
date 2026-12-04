'use strict';
const $ = selector => document.querySelector(selector);
const brands = {
  sony: ['索尼', '设置 → 设备偏好设置 → 关于 → 内部版本号', '连续按确定约 7 次，在开发者选项中打开 USB / ADB 调试。', '通用入口参考。网络调试需按具体固件确认。'],
  xiaomi: ['小米 / Redmi', '设置 → 关于 → 产品型号', '连续按确定进入开发者模式，再到「账号与安全」查看 ADB 调试。', '部分小米固件路径。其他型号需单独核对。'],
  tcl: ['TCL / 雷鸟', '设置 → 关于 → 本机信息', '查看开发者选项、ADB 或无线调试入口。安装被拒时可记录错误并查看兼容说明。', '暂无固件号也可排查。兼容方案需本机验证。'],
  coocaa: ['创维 / 酷开', '设置 → 关于 → 系统信息', '查看系统版本与调试入口，找不到时可按型号查阅厂商说明。', '部分固件接管 HOME。默认桌面及重启行为待验证。'],
  other: ['其他 Android 电视', '设置 → 系统 / 设备偏好设置 → 关于 → 内部版本号', '连续按内部版本号约 7 次，在开发者选项中开启可用的调试方式。', '通用 Android TV 路径。非 Android 系统不适用。']
};
const releases = 'https://github.com/BeatsAD/quiet-tv/releases';
const editions = {
  standard: ['Android 5 及以上', '标准版'],
  legacy14: ['Android 4.0–4.4', '兼容版'],
  legacy19: ['Android 4.4', '仅适用于 4.4，已有此档请沿用']
};

function packageRow(asset) {
  const [system, edition] = editions[asset.compatibility];
  const row = document.createElement('article');
  const info = document.createElement('div');
  const title = document.createElement('h3');
  title.textContent = system;
  const meta = document.createElement('p');
  const arch = asset.abis?.join(' / ');
  meta.textContent = [edition, arch, '构建 ' + asset.versionCode, (asset.bytes / 1048576).toFixed(1) + ' MB'].filter(Boolean).join('  ');
  const link = document.createElement('a');
  link.className = 'primary';
  link.href = asset.url;
  link.textContent = '下载 APK';
  link.setAttribute('aria-label', '下载 APK ' + system + ' ' + meta.textContent);
  info.append(title, meta);
  row.append(info, link);
  const details = document.createElement('details');
  const summary = document.createElement('summary');
  summary.textContent = 'SHA-256';
  const hash = document.createElement('code');
  hash.textContent = asset.sha256;
  details.append(summary, hash);
  row.append(details);
  return row;
}

async function refreshRelease() {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 10000);
  try {
    const response = await fetch('latest.json?check=' + Date.now(), {cache: 'no-store', signal: controller.signal});
    if (!response.ok) throw new Error('版本索引不可用');
    const data = await response.json();
    const release = data.releases?.[0];
    if (data.schemaVersion !== 1 || !/^\d+\.\d+\.\d+$/.test(data.latestVersion)
        || release?.versionName !== data.latestVersion || !/^v?\d+\.\d+\.\d+(-b\d+)?$/.test(release.tag)
        || release.url !== releases + '/tag/' + release.tag) throw new Error('版本索引无效');
    const label = release.title || 'Quiet TV ' + release.versionName;
    $('#version').textContent = label + ' ↗';
    $('#version').href = $('#release-link').href = release.url;
    $('#release-name').textContent = label;
    const order = Object.keys(editions);
    const packages = release.assets.filter(a => a.packageName === 'home.quiet.tv' && a.homeMode === 'standard'
      && order.includes(a.compatibility) && a.url.startsWith(releases + '/download/' + release.tag + '/')
      && /\.apk$/i.test(a.url) && /^[a-f0-9]{64}$/.test(a.sha256) && a.bytes > 0 && a.versionCode > 0);
    packages.sort((a, b) => order.indexOf(a.compatibility) - order.indexOf(b.compatibility));
    if (packages.length) $('#packages').replaceChildren(...packages.map(packageRow));
  } catch {
    $('#packages').textContent = '暂时无法读取安装包，请从 GitHub 发布页下载并核对校验值。';
  } finally {
    clearTimeout(timeout);
  }
}

function wireTabs(selector, activate) {
  const tabs = [...document.querySelectorAll(selector)];
  tabs.forEach((tab, index) => {
    tab.addEventListener('click', () => {
      tabs.forEach(item => { item.setAttribute('aria-selected', String(item === tab)); item.tabIndex = item === tab ? 0 : -1; });
      activate(tab);
    });
    tab.addEventListener('keydown', event => {
      let next;
      if (event.key === 'ArrowRight') next = (index + 1) % tabs.length;
      if (event.key === 'ArrowLeft') next = (index - 1 + tabs.length) % tabs.length;
      if (event.key === 'Home') next = 0;
      if (event.key === 'End') next = tabs.length - 1;
      if (next !== undefined) { event.preventDefault(); tabs[next].focus(); tabs[next].click(); }
    });
  });
}
wireTabs('[data-brand]', tab => {
  const brand = tab.dataset.brand;
  const [, route, detail, note] = brands[brand];
  $('#brand-route').textContent = route;
  $('#brand-detail').textContent = detail;
  $('#brand-note').textContent = note;
  $('#brand-panel').setAttribute('aria-labelledby', tab.id);
});
wireTabs('[data-method]', tab => {
  ['phone', 'agent', 'manual'].forEach(method => $('#' + method + '-panel').hidden = tab.dataset.method !== method);
});
let toastTimer;
function toast(message) {
  clearTimeout(toastTimer);
  $('#toast').textContent = message;
  $('#toast').hidden = false;
  toastTimer = setTimeout(() => $('#toast').hidden = true, 3500);
}
document.querySelectorAll('[data-copy]').forEach(button => button.addEventListener('click', async () => {
  const pre = $('#' + button.dataset.copy + '-prompt');
  try {
    await navigator.clipboard.writeText(pre.textContent);
    toast('已复制，发送给电脑端 AI 助手即可。');
  } catch {
    const selection = window.getSelection();
    const range = document.createRange();
    range.selectNodeContents(pre);
    pre.focus();
    selection.removeAllRanges();
    selection.addRange(range);
    toast('已选中文字，请手动复制。');
  }
}));
refreshRelease();
