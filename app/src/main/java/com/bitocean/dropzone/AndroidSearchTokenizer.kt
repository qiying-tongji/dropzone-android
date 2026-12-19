// 使用 Android ICU 保持现有中文分词和停用词行为。
package com.bitocean.dropzone

import android.icu.text.BreakIterator
import java.util.Locale

internal class AndroidSearchTokenizer : SearchTokenizer {
    override fun words(text: String): List<String> {
        val iterator = BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE)
        iterator.setText(text)
        val stopWords = setOf("的", "了", "找", "查找")
        return buildList {
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                val word = text.substring(start, end)
                if (word.any { it.isLetterOrDigit() } && word !in stopWords) add(word)
                start = end
                end = iterator.next()
            }
        }
    }
}
