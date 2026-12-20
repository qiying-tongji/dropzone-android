package com.bitocean.dropzone

// 识别标签按完整英文单词匹配，避免把 vacation 中的 cat 当作动物。
private val labelWords = Regex("[a-z]+")
internal fun collectionTags(item: Memory) = item.tags.split(Regex("[ ,，]+")).filter(String::isNotBlank)

internal fun matchingCollection(name:String, items:List<Memory>):List<Memory> {
  val terms=when(name){
   "人物"->listOf("people","person","human","woman","man","girl","boy","portrait","model","face","child","baby","fashion","clothing","dress","jeans","swimwear","beauty")
   "风景"->listOf("scenery","landscape","sky","beach","sea","ocean","flower","plant","field","mountain","sunset","nature","vacation")
   "建筑"->listOf("building","architecture","church","cathedral","tower","house","landmark","city","skyline")
   "动物"->listOf("animal","bird","insect","butterfly","dog","cat","fish","wing")
   "美食"->listOf("food","dish","dessert","bread","ingredient","tableware","cup","saucer","cookie","drink")
   else->emptyList()
  }
  return items.filter { item ->
   if (item.kind=="photo" && item.state=="unavailable") return@filter false
   when {
    name in collectionTags(item) -> true
    item.kind!="photo" -> false
    name=="文字图片" -> item.ocr.isNotBlank()
    terms.isEmpty() -> false
    else -> labelWords.findAll(SearchTextRules.normalize(item.labels+" "+item.labelsEn)).any { it.value in terms }
   }
  }
}
