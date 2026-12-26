(() => {
    // Local QA and preview channels must not send hits to the production property.
    if (!['ma-films.web.app', 'ma-films.firebaseapp.com'].includes(window.location.hostname)) return;

    const id = 'G-3PGGR4FRLC';
    window.dataLayer = window.dataLayer || [];
    function gtag() { window.dataLayer.push(arguments); }

    gtag('js', new Date());
    gtag('config', id);
    const tag = document.createElement('script');
    tag.async = true;
    tag.src = 'https://www.googletagmanager.com/gtag/js?id=' + id;
    document.head.append(tag);

    document.addEventListener('click', event => {
        const link = event.target.closest('a[data-store], a[hreflang]:not([aria-current])');
        if (!link) return;
        if (link.hreflang) {
            gtag('event', 'change_language', { language: link.hreflang });
        } else {
            gtag('event', 'download_app_click', { platform: 'android', source: link.dataset.store });
        }
    });
})();
