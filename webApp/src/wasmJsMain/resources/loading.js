// Any failure before the app shows: say so instead of spinning forever. A file, not inline: the CSP allows only 'self'.
function monetaStartFailed() {
    var loading = document.getElementById('loading');
    if (!loading || loading.classList.contains('failed')) return;
    loading.classList.add('failed');
    var message = document.createElement('div');
    message.className = 'error';
    message.textContent = 'Не удалось открыть moneta. Обновите страницу; если не поможет — ' +
        'нужен свежий браузер: Chrome, Firefox или Safari 18.2 и новее.';
    loading.appendChild(message);
}
// Capture: a failed <script> or other resource does not bubble its error up to window.
window.addEventListener('error', monetaStartFailed, true);
window.addEventListener('unhandledrejection', monetaStartFailed);
// The app removes #loading once it shows; a minute later something has hung (a font, a request).
setTimeout(monetaStartFailed, 60000);

// The browser has taken the drawing context away: the app cannot draw any more, the page still can.
function monetaScreenLost(text, offerReload, onReload) {
    var panel = document.getElementById('screen-lost');
    if (!panel) {
        panel = document.createElement('div');
        panel.id = 'screen-lost';
        panel.setAttribute('role', 'alert');
        panel.appendChild(document.createElement('div')).className = 'text';
        document.body.appendChild(panel);
    }
    var message = panel.querySelector('.text');
    if (message.textContent !== text) message.textContent = text;
    var button = panel.querySelector('button');
    if (offerReload && !button) {
        button = panel.appendChild(document.createElement('button'));
        button.type = 'button';
        button.textContent = 'Обновить страницу';
        button.addEventListener('click', function () { onReload(); });
        button.focus();
    }
}
