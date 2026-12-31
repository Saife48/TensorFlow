package com.tensorflow.engine

/** Packed RGB (U8, RGB24) image returned from the native engine. */
class GenResult(val width: Int, val height: Int, val pixels: ByteArray)
