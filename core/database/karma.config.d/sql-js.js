// sql.js for the tests, as on the web page: the script before the tests, its wasm next to the page.
// A root mocha hook loads it once, so the tests open databases synchronously, as the JVM tests do.
const path = require('path');
const sqlJsDist = path.resolve(__dirname, '../../node_modules/sql.js/dist');
const sqlJsReady = path.resolve(__dirname, 'sql-js-ready.js');
require('fs').writeFileSync(
    sqlJsReady,
    'before(function () { return initSqlJs({ locateFile: function (f) { return f; } })' +
        '.then(function (sql) { globalThis.monetaTestSqlJs = sql; }); });\n',
);
config.files.unshift(
    { pattern: sqlJsDist + '/sql-wasm.js', included: true, watched: false },
    { pattern: sqlJsReady, included: true, watched: false },
);
config.files.push({ pattern: sqlJsDist + '/sql-wasm.wasm', included: false, served: true, watched: false });
config.proxies['/sql-wasm.wasm'] = '/absolute' + sqlJsDist + '/sql-wasm.wasm';
// The random sequences of writes take longer than the two seconds mocha allows by default.
config.client = Object.assign({}, config.client);
config.client.mocha = Object.assign({}, config.client.mocha, { timeout: 60000 });
