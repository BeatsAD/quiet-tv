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

const menu = $('.menu');
menu.hidden = false;
function closeMenu() {
  menu.setAttribute('aria-expanded', 'false');
}
menu.addEventListener('click', () => {
  menu.setAttribute('aria-expanded', String(menu.getAttribute('aria-expanded') !== 'true'));
});
document.addEventListener('click', event => {
  if (!menu.contains(event.target)) closeMenu();
});
document.addEventListener('focusin', event => {
  if (!event.target.closest('.masthead')) closeMenu();
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && menu.getAttribute('aria-expanded') === 'true') {
    closeMenu();
    menu.focus();
  }
});

// Leave each screenshot linked to the full image for new tabs and older browsers.
const viewer = $('#viewer');
if (typeof viewer.showModal === 'function') {
  const links = [...document.querySelectorAll('a.original')];
  const originals = links.filter((item, index) => links.findIndex(x => x.href === item.href) === index);
  const zoom = $('.zoom');
  const photo = new Image();
  photo.id = 'photo';
  zoom.appendChild(photo);
  const frame = $('.photo-frame');
  let current = 0;
  zoom.addEventListener('click', event => {
    const enlarge = zoom.getAttribute('aria-pressed') !== 'true';
    const x = event.detail ? event.offsetX / photo.clientWidth : 0.5;
    const y = event.detail ? event.offsetY / photo.clientHeight : 0.5;
    zoom.setAttribute('aria-pressed', String(enlarge));
    if (enlarge) {
      frame.scrollLeft = photo.clientWidth * x - frame.clientWidth / 2;
      frame.scrollTop = photo.clientHeight * y - frame.clientHeight / 2;
    }
  });
  function showPhoto(index) {
    current = (index + originals.length) % originals.length;
    const link = originals[current];
    zoom.setAttribute('aria-pressed', 'false');
    photo.alt = link.querySelector('img').alt;
    photo.src = link.href;
    $('#full-size').href = link.href;
    $('#photo-title').textContent = link.getAttribute('aria-label').replace(/^放大/, '');
    $('#counter').textContent = (current + 1) + ' / ' + originals.length;
  }
  links.forEach((link) => link.addEventListener('click', event => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    showPhoto(originals.findIndex(item => item.href === link.href));
    viewer.showModal();
  }));
  viewer.querySelector('.close').addEventListener('click', () => viewer.close());
  $('.previous').addEventListener('click', () => showPhoto(current - 1));
  $('.next').addEventListener('click', () => showPhoto(current + 1));
  viewer.addEventListener('click', event => {
    if (event.target === viewer) viewer.close();
  });
  viewer.addEventListener('keydown', event => {
    if (event.key === 'ArrowLeft') showPhoto(current - 1);
    if (event.key === 'ArrowRight') showPhoto(current + 1);
  });
  let start;
  photo.addEventListener('touchstart', event => {
    start = event.touches.length === 1 && zoom.getAttribute('aria-pressed') === 'false'
      ? event.touches[0] : null;
  });
  photo.addEventListener('touchend', event => {
    if (!start || (window.visualViewport && window.visualViewport.scale > 1)) return;
    const end = event.changedTouches[0];
    const dx = end.clientX - start.clientX;
    if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(end.clientY - start.clientY)) {
      showPhoto(current + (dx < 0 ? 1 : -1));
    }
  });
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

// Keep native expandable sections available without dialog support.
const featureDetail = $('#feature-detail');
if (typeof featureDetail.showModal === 'function') {
  let origin;
  document.querySelectorAll('.feature summary').forEach(trigger => {
    trigger.setAttribute('aria-haspopup', 'dialog');
    trigger.addEventListener('click', event => {
      event.preventDefault();
      origin = trigger;
      const story = trigger.nextElementSibling;
      featureDetail.setAttribute('aria-labelledby', story.querySelector('h3').id);
      featureDetail.append(story);
      featureDetail.showModal();
      featureDetail.scrollTop = 0;
    });
  });
  featureDetail.querySelector('button').addEventListener('click', () => featureDetail.close());
  featureDetail.addEventListener('click', event => {
    if (event.target === featureDetail) featureDetail.close();
  });
  featureDetail.addEventListener('close', () => {
    origin.after(featureDetail.querySelector('.story'));
    featureDetail.removeAttribute('aria-labelledby');
    origin.focus({preventScroll: true});
  });
}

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
