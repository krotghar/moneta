;(function (config) {
    const loader = require('path').resolve(__dirname, '../../../../webApp/webpack/skiko-tail-calls.js');
    config.module.rules.push({ test: /[\\/]skiko\.mjs$/, use: [loader] });
    if (config.mode !== 'production') return;
    config.plugins.push({
        apply(compiler) {
            const { Compilation, WebpackError } = compiler.webpack;
            compiler.hooks.compilation.tap('SkikoTailCalls', (compilation) => {
                const stage = Compilation.PROCESS_ASSETS_STAGE_REPORT;
                compilation.hooks.processAssets.tap({ name: 'SkikoTailCalls', stage }, (assets) => {
                    try {
                        require(loader).check(assets['moneta.js'].source().toString());
                    } catch (e) {
                        compilation.errors.push(new WebpackError(e.message));
                    }
                });
            });
        },
    });
})(config);
