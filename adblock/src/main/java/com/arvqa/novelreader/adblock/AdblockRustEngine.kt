package com.arvqa.novelreader.adblock

/** [FilterEngine] backed by Brave's adblock-rust (MPL-2.0) through JNI. */
class AdblockRustEngine private constructor(private val ptr: Long) : FilterEngine {

    override fun shouldBlock(request: FilterRequest): Boolean =
        nativeShouldBlock(ptr, request.url, request.pageUrl, request.type)

    override fun cosmeticCss(pageUrl: String): String = nativeCosmeticCss(ptr, pageUrl)

    override fun genericCss(pageUrl: String, classes: List<String>, ids: List<String>): String =
        nativeGenericCss(ptr, pageUrl, classes.toTypedArray(), ids.toTypedArray())

    companion object {
        init {
            System.loadLibrary("adblock_jni")
        }

        /** Compiles raw filter lists into a serialized engine. Takes seconds: call it off the main thread. */
        fun compile(lists: List<String>): ByteArray = nativeCompile(lists.toTypedArray())

        /** Loads an engine serialized by [compile], or returns null if [serialized] is not one. */
        fun load(serialized: ByteArray): AdblockRustEngine? =
            nativeLoad(serialized).takeIf { it != 0L }?.let(::AdblockRustEngine)

        @JvmStatic private external fun nativeCompile(lists: Array<String>): ByteArray
        @JvmStatic private external fun nativeLoad(serialized: ByteArray): Long
        @JvmStatic private external fun nativeShouldBlock(ptr: Long, url: String, pageUrl: String, type: String): Boolean
        @JvmStatic private external fun nativeCosmeticCss(ptr: Long, pageUrl: String): String
        @JvmStatic private external fun nativeGenericCss(ptr: Long, pageUrl: String, classes: Array<String>, ids: Array<String>): String
    }
}
