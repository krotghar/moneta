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
window.addEventListener('error', monetaStartFailed);
window.addEventListener('unhandledrejection', monetaStartFailed);
