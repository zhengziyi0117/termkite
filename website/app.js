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
        'TermKite（纸鸢）是纯原生 Kotlin Jetpack Compose + ConnectBot termlib + Rust 打造的轻量 Android SSH 终端。支持原生拖选与链接直达、多路径自动探测 Herdr、自定义终端字体与实况通知 / 灵动岛保活。',
      downloadApk: '下载 Android ARM64 APK',
      allReleases: '查看全部 Releases',
      heroMetaFallback: '纯原生 Kotlin Compose + Rust · 超轻量单包 · 独立签名',
      featuresTitle: '为移动端重塑的原生 SSH 体验',
      featuresSub: '极简 Rust 引擎配纯原生 Jetpack Compose，快、轻、顺手。',
      f1Title: '极简 Rust 核心 + 原生 Compose',
      f1Desc:
        '彻底告别 WebView 与 JS 运行时。基于 ConnectBot termlib (libvterm) + Rust (russh) 直接 JNI 流式传输，支持触摸点击与滑动鼠标上报、可自定义快捷键栏、原生水滴选区与 URL/文件直达。',
      f2Title: 'Tailscale & MagicDNS 直连',
      f2Desc:
        '复用本机已连接的 Tailscale 网络，直接输入 MagicDNS 主机名或 100.x 私网 IP 秒连内网服务器，内置 Ed25519 密钥生成与 Keystore 加密存储。',
      f3Title: '原生 Herdr AI 控制台与多路径探测',
      f3Desc:
        '免进终端即可操控 agy / claude / codex / cursor 等远端 AI 会话，自动过滤分屏伴随终端、发现真实模型与配额，并覆盖常见路径一键直连。',
      f4Title: 'Material You + 终端字体自定义',
      f4Desc:
        'Android 12+ 支持动态配色，普通桌面图标的箭头跟随系统配色，光标保持白色。终端可选 JetBrains Mono、系统等宽字体或导入本地 .ttf / .otf 字体。',
      f5Title: '后台保活与灵动岛 / 实况通知',
      f5Desc:
        '内置前台保活服务，适配 Android 16 Live Updates 与澎湃焦点通知元数据，状态栏/锁屏实时展示当前主机、延迟与一键断开按钮。',
      f6Title: '纯粹开源 · 零商业冗余',
      f6Desc:
        '基于 AGPL-3.0 开源协议，无内购、无语音冗余、无第三方追踪，专注于把移动端 SSH 终端做到轻快、顺手、好看。',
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
      footerNote: 'TermKite v3 原生架构（Kotlin Compose + Rust）· 采用 AGPL-3.0-or-later 开源许可。',
    },
    en: {
      brandSub: 'Mobile SSH',
      navFeatures: 'Features',
      navDownload: 'Download',
      navVerify: 'Verify',
      heroBadge: 'Android ARM64 · Pure Native v3',
      heroTitleLine1: 'Light as a kite,',
      heroTitleLine2: 'command every host in hand',
      heroLead:
        'TermKite is a lightweight pure native Android SSH terminal built with Kotlin Jetpack Compose, ConnectBot termlib, and Rust (russh). Enjoy native text selection, clickable links & remote files, reliable Herdr auto-detection, custom terminal fonts, and Live Updates.',
      downloadApk: 'Download Android ARM64 APK',
      allReleases: 'View All Releases',
      heroMetaFallback: 'Pure Native Kotlin Compose + Rust · Ultra-lightweight APK · Signed',
      featuresTitle: 'Native SSH, reimagined for mobile',
      featuresSub: 'Minimal Rust core paired with pure Jetpack Compose Material 3 — fast, tiny, and focused.',
      f1Title: 'Minimal Rust Core + Jetpack Compose',
      f1Desc:
        'Zero WebView or JS runtime overhead. Powered by ConnectBot termlib (libvterm) + Rust (russh) over direct JNI streaming, with touch mouse click/scroll reporting, customizable ExtraKeys shortcuts, native selection handles, and URL/file opening.',
      f2Title: 'Tailscale & MagicDNS Ready',
      f2Desc:
        'Uses your device’s active Tailscale network directly—connect by MagicDNS hostname or 100.x IP, with built-in Ed25519 keygen and Android Keystore encryption.',
      f3Title: 'Native Herdr AI Console & Auto-Detection',
      f3Desc:
        'Control remote agy, claude, codex, and cursor AI sessions natively outside the terminal with split-shell filtering, live model/quota discovery, and multi-path probing.',
      f4Title: 'Material You + Custom Terminal Fonts',
      f4Desc:
        'On Android 12+, the standard app icon uses the system accent for its arrow and keeps the cursor white. Choose JetBrains Mono, the system monospace font, or a local .ttf or .otf file for the terminal.',
      f5Title: 'Keep-Alive & Live Updates / Island',
      f5Desc:
        'Foreground service with Android 16 Live Updates and HyperIsland metadata displays host status, latency, and one-tap disconnect on status bar and lock screen.',
      f6Title: 'Pure Open Source · Zero Bloat',
      f6Desc:
        'Licensed under AGPL-3.0-or-later with no billing, no voice bloat, and no tracking—just a fast, clean, native Android SSH client.',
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
      footerNote: 'TermKite v3 Pure Native (Kotlin Compose + Rust) · Licensed under AGPL-3.0-or-later.',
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
