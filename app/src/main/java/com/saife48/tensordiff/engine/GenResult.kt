package com.saife48.tensordiff.engine

/** Planar RGB (U8, CHW) image returned from the native engine. */
class GenResult(val width: Int, val height: Int, val pixels: ByteArray)
