'use strict';
const $ = selector => document.querySelector(selector);
// Keep the pre-rendered links usable even if the background request fails.
async function refreshRelease() {
  try {
    const response = await fetch('downloads.html', {cache: 'no-cache', redirect: 'error', priority: 'low'});
    if (!response.ok) return;
    const doc = new DOMParser().parseFromString(await response.text(), 'text/html');
    const next = doc.querySelector('#packages');
    const current = $('#packages');
    if (!next || current.querySelector('[aria-busy=true]') ||
        !(Date.parse(next.dataset.checked) > Date.parse(current.dataset.checked))) return;
    current.replaceWith(next);
    $('#version').textContent = next.dataset.title + ' ↗';
    $('#release-name').textContent = next.dataset.title;
    $('#version').href = $('#release-link').href = next.dataset.url;
  } catch {
    // The installed page already contains the release published with this build.
  }
}

const MIRROR_TIMEOUT_MS = 30000;

async function fetchMirror(url, integrity) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), MIRROR_TIMEOUT_MS);
  try {
    const response = await fetch(url, {
      credentials: 'omit',
      referrerPolicy: 'no-referrer',
      integrity,
      signal: controller.signal,
    });
    return response.ok ? await response.blob() : null;
  } catch {
    return null;
  } finally {
    clearTimeout(timeout);
  }
}

function savePackage(file, filename) {
  const url = URL.createObjectURL(file);
  const save = document.createElement('a');
  save.href = url;
  save.download = filename;
  document.body.append(save);
  save.click();
  save.remove();
  setTimeout(() => URL.revokeObjectURL(url), 30000);
}

$('#download').addEventListener('click', async event => {
  const link = event.target.closest('a[data-integrity]');
  if (!link || event.defaultPrevented || event.button !== 0 ||
      event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  if (typeof AbortController !== 'function' || typeof Request !== 'function' ||
      !('integrity' in Request.prototype) || !('download' in link) ||
      typeof URL.createObjectURL !== 'function') return;

  event.preventDefault();
  if (link.getAttribute('aria-busy') === 'true') return;
  link.setAttribute('aria-busy', 'true');
  link.textContent = '下载中…';
  try {
    const mirrors = link.closest('#packages').dataset.mirrors.split(' ');
    for (const host of mirrors) {
      const file = await fetchMirror(`https://${host}/${link.href}`, link.dataset.integrity);
      if (file) {
        savePackage(file, link.dataset.filename);
        return;
      }
      link.textContent = '切换线路中…';
    }
    window.location.assign(link.href);
  } finally {
    link.textContent = '下载';
    link.removeAttribute('aria-busy');
  }
});

function wireTabs(selector) {
  const tabs = [...document.querySelectorAll(selector)];
  const panels = tabs.map(tab => document.getElementById(tab.getAttribute('aria-controls')));
  tabs.forEach((tab, index) => {
    panels[index].hidden = tab.getAttribute('aria-selected') !== 'true';
    tab.addEventListener('click', () => {
      tabs.forEach((item, itemIndex) => {
        const selected = itemIndex === index;
        item.setAttribute('aria-selected', String(selected));
        item.tabIndex = selected ? 0 : -1;
        panels[itemIndex].hidden = !selected;
      });
      if (tab.hasAttribute('data-brand')) {
        tab.scrollIntoView({block: 'nearest', inline: 'nearest'});
      }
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
wireTabs('[data-brand]');
wireTabs('[data-method]');
wireTabs('.feature-tabs [role=tab]');
$('.feature-tabs').hidden = false;

function openAdbGuide() {
  if (window.location.hash === '#adb') $('#adb').open = true;
}
openAdbGuide();
window.addEventListener('hashchange', openAdbGuide);
let toastTimer;
function toast(message) {
  clearTimeout(toastTimer);
  $('#toast').textContent = message;
  $('#toast').hidden = false;
  toastTimer = setTimeout(() => $('#toast').hidden = true, 3500);
}
async function copyText(target) {
  try {
    await navigator.clipboard.writeText(target.textContent);
    return true;
  } catch {
    const selection = window.getSelection();
    const range = document.createRange();
    range.selectNodeContents(target);
    target.focus();
    selection.removeAllRanges();
    selection.addRange(range);
    return false;
  }
}

const copyFallback = '已选中文字，请手动复制。';
document.querySelectorAll('[data-copy]').forEach(button => button.addEventListener('click', async () => {
  const target = $('#' + button.dataset.copy + '-prompt');
  const copied = await copyText(target);
  toast(copied ? '已复制，发送给电脑端 AI 助手即可。' : copyFallback);
}));

$('#qq-copy').addEventListener('click', async () => {
  const copied = await copyText($('#qq-join-code'));
  $('#qq-copy-status').textContent = copied ? '已复制' : copyFallback;
});
window.addEventListener('load', refreshRelease, {once: true});
