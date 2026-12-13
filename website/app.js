(() => {
  const REPO = 'zhengziyi0117/termkite';
  const API_URL = `https://api.github.com/repos/${REPO}/releases?per_page=10`;

  const I18N = {
    zh: {
      brandSub: '纸鸢',
      navFeatures: '特性',
      navDownload: '下载',
      navVerify: '签名校验',
      heroBadge: 'Android ARM64 · 开源预览版',
      heroTitleLine1: '轻盈如鸢，',
      heroTitleLine2: '掌上掌控每一台主机',
      heroLead:
        'TermKite（纸鸢）是面向手机设计的原生 SSH 终端。基于 Rust 核心构建，支持从主机列表一键恢复会话、直连 Tailscale MagicDNS，以及 Material 动态色彩与系统字体体验。',
      downloadApk: '下载 Android ARM64 APK',
      allReleases: '查看全部 Releases',
      heroMetaFallback: '独立签名包 · 离线内置 JS 运行时 · 可与 Whip 共存',
      featuresTitle: '为移动端重塑的 SSH 体验',
      featuresSub: '保留原生 Rust 引擎的高性能，精简交互路径，打开即用。',
      f1Title: 'Rust 原生核心 + R8 优化',
      f1Desc:
        'SSH 协议栈、终端解析与会话管理运行在 ARM64 原生 Rust 库（thin-LTO 优化），配合 Android R8 裁剪与异步字体加载，冷启动快、内存稳。',
      f2Title: 'Tailscale & MagicDNS 直连',
      f2Desc:
        '复用系统已连接的 Tailscale 网络，直接输入 MagicDNS 主机名或私网 IP 快速接入内网服务器，免去繁琐端口映射。',
      f3Title: '主机列表与秒速恢复',
      f3Desc:
        '首页直观呈现当前在线会话、延迟与主机清单，支持一键恢复活跃终端，也支持从 Herdr 无缝切换多会话工作区。',
      f4Title: 'Material 动态色彩与系统字体',
      f4Desc:
        '在 Android 12+ 自动贴合系统莫奈动态配色，界面回归清晰锐利的系统字体，代码与终端保持 JetBrains Mono 等宽排版。',
      f5Title: '单手友好的终端操控',
      f5Desc:
        '精简底部导航与终端控制栏，支持常用组合键、语音/剪贴板输入、远程文件浏览与代码预览，手机上也能高效排障。',
      f6Title: '完全开源 · 独立包名共存',
      f6Desc:
        '基于 AGPL-3.0 开源协议，离线内置完整 JS 运行时，包名 io.github.zhengziyi0117.termkite 可与上游 Whip 同机共存。',
      downloadTitle: '下载与自动发布',
      downloadSub: '每次推送 main 自动构建签名并更新预览版 Release；打 v* 标签自动发布正式版。',
      tagPreview: '滚动预览版 · preview',
      previewDesc:
        '跟随 main 分支自动构建并签名，包含最新功能与性能优化，适合尝鲜与持续覆盖升级。',
      downloadPreview: '下载预览版 APK',
      tagStable: '正式发行版 · stable',
      stablePendingTitle: '等待首个正式标签发布',
      stablePendingDesc:
        '推送 v* 标签（如 v2.9.0）后会自动编译、签名并发布正式版 Release 到此处。',
      openReleases: '前往 Releases 页面',
      downloadStable: '下载正式版 APK',
      verifyTitle: '安装与签名校验',
      verifySub: '确认安装包来源可信，后续覆盖安装需沿用同一签名证书。',
      pkgLabel: 'Android 包名（Application ID）',
      fpLabel: '签名证书 SHA-256 指纹',
      cmdLabel: '本地校验命令',
      copy: '复制',
      copied: '已复制',
      footerSource: '源码',
      footerNote: '基于 Whip 开源项目开发 · 采用 AGPL-3.0-or-later 许可。',
    },
    en: {
      brandSub: 'Mobile SSH',
      navFeatures: 'Features',
      navDownload: 'Download',
      navVerify: 'Verify',
      heroBadge: 'Android ARM64 · Open-Source Preview',
      heroTitleLine1: 'Light as a kite,',
      heroTitleLine2: 'command every host in hand',
      heroLead:
        'TermKite is a phone-first native SSH terminal powered by a Rust core. Resume sessions directly from your host list, connect over Tailscale MagicDNS, and enjoy Material You dynamic colors with crisp system typography.',
      downloadApk: 'Download Android ARM64 APK',
      allReleases: 'View All Releases',
      heroMetaFallback: 'Signed standalone APK · Bundled JS runtime · Coexists with Whip',
      featuresTitle: 'SSH reimagined for mobile',
      featuresSub: 'Native Rust performance paired with streamlined navigation that stays out of your way.',
      f1Title: 'Rust Native Core + R8 Optimized',
      f1Desc:
        'SSH transport, terminal parsing, and session state run in an ARM64 thin-LTO Rust library, paired with Android R8 shrinking and non-blocking startup fonts.',
      f2Title: 'Tailscale & MagicDNS Ready',
      f2Desc:
        'Uses your device’s active Tailscale network directly—connect by MagicDNS hostname or tailnet IP without port forwarding.',
      f3Title: 'Instant Host Resume',
      f3Desc:
        'See active sessions, latency, and saved hosts at a glance, resume terminals in one tap, or jump into Herdr workspaces.',
      f4Title: 'Material Dynamic Color & System Fonts',
      f4Desc:
        'Adapts automatically to Android 12+ Material You palettes with native system UI fonts and JetBrains Mono for code and terminals.',
      f5Title: 'One-Handed Terminal Controls',
      f5Desc:
        'Clean bottom navigation and terminal rail with quick modifiers, clipboard/voice input, remote file browsing, and code preview.',
      f6Title: 'Open Source & Coexists Safely',
      f6Desc:
        'Licensed under AGPL-3.0-or-later with an offline JS bundle and its own package ID (io.github.zhengziyi0117.termkite) alongside Whip.',
      downloadTitle: 'Downloads & Automated Releases',
      downloadSub: 'Pushes to main update the rolling preview release; v* tags publish versioned stable releases automatically.',
      tagPreview: 'Rolling Preview · preview',
      previewDesc:
        'Automatically built and signed from main with the latest improvements and performance tuning.',
      downloadPreview: 'Download Preview APK',
      tagStable: 'Stable Release · stable',
      stablePendingTitle: 'No tagged stable release yet',
      stablePendingDesc:
        'Push a version tag (such as v2.9.0) to automatically build, sign, and publish a stable GitHub Release here.',
      openReleases: 'Open Releases',
      downloadStable: 'Download Stable APK',
      verifyTitle: 'Install & Verify Signature',
      verifySub: 'Verify your APK checksum and signing certificate before installing or upgrading.',
      pkgLabel: 'Android Application ID',
      fpLabel: 'Signing Certificate SHA-256 Fingerprint',
      cmdLabel: 'Verify Checksum Command',
      copy: 'Copy',
      copied: 'Copied',
      footerSource: 'Source',
      footerNote: 'Built on open-source Whip · Licensed under AGPL-3.0-or-later.',
    },
  };

  let currentLang = localStorage.getItem('termkite-lang') || (navigator.language.startsWith('zh') ? 'zh' : 'en');
  const root = document.documentElement;
  const storedTheme = localStorage.getItem('termkite-theme');
  const prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
  let currentTheme = storedTheme || (prefersDark ? 'dark' : 'light');

  function applyTheme(theme) {
    currentTheme = theme;
    root.setAttribute('data-theme', theme);
    localStorage.setItem('termkite-theme', theme);
    const btn = document.getElementById('theme-toggle');
    if (btn) btn.textContent = theme === 'dark' ? '☀' : '☾';
  }

  function applyLang(lang) {
    currentLang = lang;
    root.lang = lang === 'zh' ? 'zh-CN' : 'en';
    localStorage.setItem('termkite-lang', lang);
    const dict = I18N[lang];
    document.querySelectorAll('[data-i18n]').forEach(el => {
      const key = el.getAttribute('data-i18n');
      if (key && dict[key]) el.textContent = dict[key];
    });
    const toggle = document.getElementById('lang-toggle');
    if (toggle) toggle.textContent = lang === 'zh' ? 'EN' : '中文';
  }

  function formatBytes(bytes) {
    if (!bytes || Number.isNaN(bytes)) return '';
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }

  function formatDate(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    return d.toLocaleDateString(currentLang === 'zh' ? 'zh-CN' : 'en-US', {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
    });
  }

  async function loadReleases() {
    try {
      const res = await fetch(API_URL, { headers: { Accept: 'application/vnd.github+json' } });
      if (!res.ok) return;
      const releases = await res.json();
      if (!Array.isArray(releases) || releases.length === 0) return;

      const preview = releases.find(r => r.tag_name === 'preview' || r.prerelease);
      const stable = releases.find(r => !r.prerelease && !r.draft);

      if (preview) {
        const apk = (preview.assets || []).find(a => a.name.endsWith('.apk'));
        const sha = (preview.assets || []).find(a => a.name.endsWith('.sha256'));
        const dateEl = document.getElementById('preview-date');
        const titleEl = document.getElementById('preview-title');
        const sizeEl = document.getElementById('preview-size');
        const apkLink = document.getElementById('preview-apk-link');
        const shaLink = document.getElementById('preview-sha-link');

        if (dateEl) dateEl.textContent = formatDate(preview.published_at || preview.created_at);
        if (titleEl && preview.name) titleEl.textContent = preview.name;
        if (apk) {
          if (sizeEl) sizeEl.textContent = formatBytes(apk.size);
          if (apkLink) apkLink.href = apk.browser_download_url;
        }
        if (sha && shaLink) shaLink.href = sha.browser_download_url;
      }

      if (stable) {
        const apk = (stable.assets || []).find(a => a.name.endsWith('.apk'));
        const sha = (stable.assets || []).find(a => a.name.endsWith('.sha256'));
        const dateEl = document.getElementById('stable-date');
        const titleEl = document.getElementById('stable-title');
        const descEl = document.getElementById('stable-desc');
        const sizeEl = document.getElementById('stable-size');
        const apkLink = document.getElementById('stable-apk-link');
        const shaLink = document.getElementById('stable-sha-link');

        if (dateEl) dateEl.textContent = formatDate(stable.published_at || stable.created_at);
        if (titleEl) {
          titleEl.removeAttribute('data-i18n');
          titleEl.textContent = stable.name || `TermKite ${stable.tag_name}`;
        }
        if (descEl) {
          descEl.removeAttribute('data-i18n');
          descEl.textContent = currentLang === 'zh'
            ? `正式版本 ${stable.tag_name}，通过 GitHub Actions 自动构建、签名并验证。`
            : `Signed stable release ${stable.tag_name}, automatically built and verified via GitHub Actions.`;
        }
        if (apk) {
          if (sizeEl) sizeEl.textContent = formatBytes(apk.size);
          if (apkLink) {
            apkLink.href = apk.browser_download_url;
            apkLink.classList.remove('btn-secondary');
            apkLink.classList.add('btn-primary');
            apkLink.setAttribute('data-i18n', 'downloadStable');
            apkLink.textContent = I18N[currentLang].downloadStable;
          }
        }
        if (sha && shaLink) {
          shaLink.href = sha.browser_download_url;
          shaLink.classList.remove('hidden');
        }
      }

      const featured = stable || preview;
      if (featured) {
        const apk = (featured.assets || []).find(a => a.name.endsWith('.apk'));
        const pill = document.getElementById('release-pill');
        const meta = document.getElementById('release-meta');
        const primaryBtn = document.getElementById('primary-download');
        if (pill) {
          pill.removeAttribute('data-i18n');
          pill.textContent = `${featured.tag_name} · Android ARM64`;
        }
        if (apk && primaryBtn) primaryBtn.href = apk.browser_download_url;
        if (apk && meta) {
          meta.removeAttribute('data-i18n');
          meta.textContent = `${apk.name} · ${formatBytes(apk.size)} · ${formatDate(featured.published_at || featured.created_at)}`;
        }
      }
    } catch {
      // Keep fallback links when GitHub API is unreachable or rate-limited.
    }
  }

  document.getElementById('theme-toggle')?.addEventListener('click', () => {
    applyTheme(currentTheme === 'dark' ? 'light' : 'dark');
  });

  document.getElementById('lang-toggle')?.addEventListener('click', () => {
    applyLang(currentLang === 'zh' ? 'en' : 'zh');
  });

  document.querySelectorAll('.copy-btn').forEach(btn => {
    btn.addEventListener('click', async () => {
      const value = btn.getAttribute('data-copy');
      if (!value) return;
      try {
        await navigator.clipboard.writeText(value);
        btn.textContent = I18N[currentLang].copied;
        setTimeout(() => {
          btn.textContent = I18N[currentLang].copy;
        }, 1600);
      } catch {
        // Ignore clipboard errors in restricted contexts.
      }
    });
  });

  applyTheme(currentTheme);
  applyLang(currentLang);
  loadReleases();
})();
