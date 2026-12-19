// 分词边界允许规则测试替换平台实现。
package com.bitocean.dropzone

internal fun interface SearchTokenizer {
    fun words(text: String): List<String>
}
