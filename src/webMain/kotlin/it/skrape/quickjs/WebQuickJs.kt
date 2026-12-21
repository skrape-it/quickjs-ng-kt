@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package it.skrape.quickjs

import kotlin.js.JsAny

public actual val quickJsVersion: String get() = engine.version()
public actual fun openQuickJs(): QuickJs = WebQuickJs()

// A worker owns its own Wasm instance. Each realm has a separate QuickJS runtime and globals.
private val engine by lazy { instantiate(quickJsBinary()) }

private class WebQuickJs : Realm<JsAny>() {
    private val handle = engine.open().also { check(it != 0) { "Could not create QuickJS realm" } }

    override fun checkThread() = Unit
    override fun prepare(source: String): JsAny = requireNotNull(engine.encode(source)) { "Invalid UTF-16" }
    override fun execute(input: JsAny): String {
        val status = engine.evaluate(handle, input)
        return result(status, engine.result(handle))
    }

    override fun release() = engine.close(handle)
}

private external interface Engine : JsAny {
    fun version(): String
    fun open(): Int
    fun encode(source: String): JsAny?
    fun evaluate(handle: Int, input: JsAny): Int
    fun result(handle: Int): String
    fun close(handle: Int)
}

// Only the JS host can instantiate a second Wasm module. Give WASI clocks and randomness,
// an empty environment and no file descriptors. Views must be renewed after memory growth.
private fun instantiate(encoded: String): Engine = js("""
(function() {
    var bytes;
    if (Uint8Array.fromBase64) {
        bytes = Uint8Array.fromBase64(encoded);
    } else {
        var binary = atob(encoded);
        bytes = new Uint8Array(binary.length);
        for (var i = 0; i < bytes.length; i++) bytes[i] = binary.charCodeAt(i);
    }
    var module = new WebAssembly.Module(bytes);
    var badFile = function() { return 8; };
    var api = new WebAssembly.Instance(module, { wasi_snapshot_preview1: {
        environ_get: function() { return 0; },
        environ_sizes_get: function(count, size) {
            var view = new DataView(api.memory.buffer);
            view.setUint32(count, 0, true);
            view.setUint32(size, 0, true);
            return 0;
        },
        clock_time_get: function(id, precision, out) {
            var ms = id === 0 ? Date.now() : performance.now();
            new DataView(api.memory.buffer).setBigUint64(out, BigInt(Math.floor(ms * 1e6)), true);
            return 0;
        },
        random_get: function(ptr, size) {
            crypto.getRandomValues(new Uint8Array(api.memory.buffer, ptr, size));
            return 0;
        },
        fd_close: badFile, fd_fdstat_get: badFile, fd_seek: badFile, fd_write: badFile,
        proc_exit: function(code) { throw new Error("QuickJS exited with " + code); }
    }}).exports;
    api._initialize();
    var encoder = new TextEncoder();
    var decoder = new TextDecoder("utf-8", { ignoreBOM: true });
    return {
        version: function() {
            var view = new Uint8Array(api.memory.buffer, api.qkt_version());
            return decoder.decode(view.subarray(0, view.indexOf(0)));
        },
        open: api.qkt_open,
        close: api.qkt_close,
        encode: function(source) {
            return source.isWellFormed() ? encoder.encode(source + "\0") : null;
        },
        evaluate: function(handle, input) {
            var ptr = api.malloc(input.length);
            if (!ptr) throw new Error("QuickJS input allocation failed");
            try {
                new Uint8Array(api.memory.buffer, ptr, input.length).set(input);
                return api.qkt_eval(handle, ptr, input.length - 1);
            } finally {
                api.free(ptr);
            }
        },
        result: function(handle) {
            return decoder.decode(new Uint8Array(api.memory.buffer, api.qkt_result(handle), api.qkt_size(handle)));
        }
    };
})()
""")
