// Compose makes a new Skia context for every resize of the window, all on the one WebGL context of the canvas. An old
// one is destroyed later, by the garbage collector, and turns the shader program off; the new one does not know that
// and draws nothing: the page goes blank. Skia turns the program off only then, so the call is left out.
const USE_PROGRAM = 'var _glUseProgram=program=>{program=GL.programs[program];';

module.exports = function (source) {
    if (source.split(USE_PROGRAM).length !== 2) {
        throw new Error('skiko.mjs has changed: glUseProgram is not recognized, the page may go blank after a resize');
    }
    return source.replace(USE_PROGRAM, 'var _glUseProgram=program=>{if(!program)return;program=GL.programs[program];');
};
