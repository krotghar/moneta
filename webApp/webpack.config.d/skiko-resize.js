;(function (config) {
    const loader = require('path').resolve(__dirname, '../../../../webApp/webpack/skiko-resize.js');
    config.module.rules.push({ test: /[\\/]skiko\.mjs$/, use: [loader] });
})(config);
