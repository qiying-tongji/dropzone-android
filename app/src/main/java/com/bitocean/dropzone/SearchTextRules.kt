// 文本标准化与标签扩展规则；与数据库和 Android 平台解耦。
package com.bitocean.dropzone

import java.text.Normalizer

internal object SearchTextRules {
 fun normalize(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase()
 fun searchTerms(token:String):List<String> = when(normalize(token)) {
  "people","person","human","人物","人像","人" -> listOf("people","person","human","woman","man","girl","boy","portrait","model","face","child","baby","fashion","clothing","dress","jeans","swimwear","beauty")
  "building","architecture","建筑","建筑物" -> listOf("building","architecture","church","cathedral","tower","house","landmark")
  "food","美食","食物","吃的" -> listOf("food","dish","dessert","bread","ingredient","tableware","cup","saucer","cookie","drink")
  "animal","animals","动物" -> listOf("animal","bird","insect","butterfly","dog","cat","fish","wing")
  "scenery","landscape","风景","景色" -> listOf("scenery","landscape","sky","beach","sea","ocean","flower","plant","field","mountain","sunset","nature")
  else -> listOf(normalize(token))
 }
}
