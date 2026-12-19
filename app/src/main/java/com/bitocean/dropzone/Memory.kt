// 不依赖 Android 的资料模型，供界面、检索规则和测试共用。
package com.bitocean.dropzone

data class Memory(val id:Long,val kind:String,val title:String,val body:String,val uri:String,val date:String,val tags:String,val ocr:String,val state:String,val automatic:Boolean,val hidden:Boolean,val labels:String,val labelsEn:String,
 val manualUri:String="",val albumUri:String="",val photoKey:String="",val ocrState:String="pending",val labelState:String="pending",val ocrRegions:String="",val titleSource:String="",
 val addedDate:String="",val occurredDate:String="",val journalTarget:Long?=null,val eventCover:Long?=null,val highlight:Boolean=false,
 val eventEndDate:String=""){
 val dateLabel:String get()=if(kind=="event"&&eventEndDate.isNotBlank())"$occurredDate 至 $eventEndDate" else date
}
