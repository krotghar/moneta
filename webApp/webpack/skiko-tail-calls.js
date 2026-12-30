// Safari 27.2 garbles whole numbers passed to a float parameter of a wasm function when the call is a tail call
// (https://bugs.webkit.org/show_bug.cgi?id=329421), and every wrapper in skiko.mjs is one: the page stays blank.
// A call inside `try` is never a tail call, and the minifier keeps the `try`.
const WRAPPER = /^export let (\w+) = \(\.\.\.a\) => \(\1 = loadedWasm\._\["\1"\]\)\(\.\.\.a\);?$/gm;

module.exports = function (source) {
    let wrapped = 0;
    const result = source.replace(WRAPPER, (_, name) => {
        wrapped++;
        return `export let ${name} = (...a) => { try { return (${name} = loadedWasm._["${name}"])(...a) } catch (e) { throw e } };`;
    });
    const exported = source.split('loadedWasm._[').length - 1;
    if (wrapped === 0 || wrapped !== exported) {
        throw new Error(`skiko.mjs has changed: ${wrapped} of ${exported} wrappers recognized, Safari 27.2 may show a blank page`);
    }
    return result;
};

// What the minifier has left: a wrapper outside `try` is a tail call again.
module.exports.check = function (bundle) {
    const all = bundle.match(/\([\w$]+=[\w$]+\._\.\w+\)\(\.\.\.[\w$]+\)/g) ?? [];
    const safe = bundle.match(/\{try\{return\([\w$]+=[\w$]+\._\.\w+\)\(\.\.\.[\w$]+\)\}catch\(/g) ?? [];
    if (safe.length === 0 || safe.length !== all.length) {
        throw new Error(`${safe.length} of ${all.length} Skiko wrappers in the bundle are protected, Safari 27.2 may show a blank page`);
    }
};
