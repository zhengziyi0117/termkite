const $ = selector => document.querySelector(selector);
const all = selector => document.querySelectorAll(selector);
const root = document.documentElement;

// Preferences are optional, even when storage is blocked.
function preference(key, fallback) {
  try { return localStorage.getItem('termkite-' + key) || fallback; }
  catch { return fallback; }
}
function remember(key, value) {
  try { localStorage.setItem('termkite-' + key, value); } catch {}
}

const words = Array.from(all('[data-en]'), el => [el, el.textContent]);
const zhTitle = document.title;
function setLanguage(lang) {
  const en = lang === 'en';
  root.lang = en ? 'en' : 'zh-CN';
  document.title = en ? 'TermKite · SSH, AI sessions and SFTP for Android' : zhTitle;
  for (const [el, zh] of words) {
    if (!el.hasAttribute('data-loaded')) el.textContent = en ? el.dataset.en : zh;
  }
  $('#lang-toggle').textContent = en ? '中文' : 'EN';
  $('#lang-toggle').ariaLabel = en ? '切换为中文' : 'Switch to English';
  $('#theme-toggle').ariaLabel = en ? 'Toggle theme' : '切换主题';
  $('#menu').ariaLabel = en ? 'Menu' : '菜单';
  $('.switcher').ariaLabel = en ? 'Workspace demo' : '工作区示例';
  all('.value button').forEach(btn => btn.ariaLabel = en ? 'Copy' : '复制');
}

function setTheme(theme) {
  root.dataset.theme = theme;
  $('#theme-toggle use').setAttribute('href', theme === 'dark' ? '#sun' : '#moon');
  $('meta[name=theme-color]').content = theme === 'dark' ? '#152324' : '#f9faf2';
}

$('#lang-toggle').onclick = () => {
  const next = root.lang === 'en' ? 'zh' : 'en';
  remember('lang', next);
  setLanguage(next);
};
$('#theme-toggle').onclick = () => {
  const next = root.dataset.theme === 'dark' ? 'light' : 'dark';
  remember('theme', next);
  setTheme(next);
};

function setMenu(open) {
  $('#navigation').classList.toggle('open', open);
  $('#menu').setAttribute('aria-expanded', String(open));
}
document.addEventListener('click', event => {
  setMenu(Boolean(event.target.closest('#menu')) && !$('#navigation').classList.contains('open'));
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && $('#navigation').classList.contains('open')) {
    setMenu(false);
    $('#menu').focus();
  }
});

const tabs = all('.switcher button');
tabs.forEach(tab => {
  tab.onclick = () => {
    tabs.forEach(btn => {
      btn.setAttribute('aria-pressed', String(tab === btn));
      document.getElementById(btn.getAttribute('aria-controls')).hidden = tab !== btn;
    });
  };
});

function openVerification() {
  if (location.hash === '#verify') $('#verify').open = true;
}
window.addEventListener('hashchange', openVerification);
$('a[href="#verify"]').addEventListener('click', () => $('#verify').open = true);
openVerification();

all('.value').forEach(row => {
  const button = document.createElement('button');
  const icon = '<svg aria-hidden="true"><use href="#copy"/></svg>';
  button.innerHTML = icon;
  button.setAttribute('aria-live', 'polite');
  button.onclick = async () => {
    const code = row.querySelector('code');
    try {
      await navigator.clipboard.writeText(code.textContent);
      button.textContent = '✓';
    } catch {
      const range = document.createRange();
      range.selectNodeContents(code);
      window.getSelection().removeAllRanges();
      window.getSelection().addRange(range);
      button.textContent = root.lang === 'en' ? 'Select' : '已选';
    }
    setTimeout(() => button.innerHTML = icon, 1800);
  };
  row.append(button);
});

// Only enhance the labels. A rate limit or a missing asset must never switch channels.
async function releaseInfo(preview) {
  const suffix = preview ? 'tags/preview' : 'latest';
  try {
    const response = await fetch('https://api.github.com/repos/zhengziyi0117/termkite/releases/' + suffix);
    if (!response.ok) return;
    const release = await response.json();
    if (release.draft || (preview ? release.tag_name !== 'preview'
      : release.prerelease || !/^v\d+\.\d+\.\d+$/.test(release.tag_name))) return;
    const apk = release.assets.find(asset => asset.name === 'TermKite-arm64.apk');
    if (!apk?.size) return;
    const size = (apk.size / 1048576).toFixed(1) + ' MiB';
    const date = new Date(apk.updated_at || release.published_at).toISOString().slice(0, 10);
    $(preview ? '[data-preview]' : '[data-info]').textContent = ' · ' + size + ' · ' + date;
    if (!preview) {
      all('[data-version]').forEach(el => {
        el.dataset.loaded = '';
        el.textContent = release.tag_name;
      });
      $('[data-size]').textContent = size + '  ·';
    }
  } catch { /* Static download and checksum links are always available. */ }
}

setLanguage(preference('lang', navigator.language.startsWith('zh') ? 'zh' : 'en'));
setTheme(preference('theme', matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'));
releaseInfo(false);
releaseInfo(true);
