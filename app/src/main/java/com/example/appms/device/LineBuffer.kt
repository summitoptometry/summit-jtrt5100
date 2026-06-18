package com.example.appms.device

/**
 * 将串口/TCP 字节流按行切分（\r / \n），每行触发一次回调。
 */
class LineBuffer(private val onLine: (String) -> Unit) {
    private val buf = StringBuilder()

    fun append(bytes: ByteArray) {
        val text = bytes.toString(Charsets.US_ASCII)
        for (ch in text) {
            when (ch) {
                '\r', '\n' -> {
                    val line = buf.toString().trim()
                    buf.setLength(0)
                    if (line.isNotEmpty()) onLine(line)
                }
                else -> buf.append(ch)
            }
        }
    }
}
