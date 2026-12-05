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
    if (!next || !(Date.parse(next.dataset.checked) > Date.parse(current.dataset.checked))) return;
    current.replaceWith(next);
    $('#version').textContent = next.dataset.title + ' ↗';
    $('#release-name').textContent = next.dataset.title;
    $('#version').href = $('#release-link').href = next.dataset.url;
  } catch {
    // The installed page already contains the release published with this build.
  }
}

function wireTabs(selector) {
  const tabs = [...document.querySelectorAll(selector)];
  const panels = tabs.map(tab => document.getElementById(tab.getAttribute('aria-controls')));
  tabs.forEach((tab, index) => {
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
window.addEventListener('load', refreshRelease, {once: true});
