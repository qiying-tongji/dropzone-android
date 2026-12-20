// 共享页面框架、样式与基础控件。
package com.bitocean.dropzone

import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.dp(v:Int)=(v*resources.displayMetrics.density).toInt()
internal fun MainActivity.shape(c:Int,r:Int=16,stroke:Int?=null)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat();stroke?.let{setStroke(dp(1),it)}}
internal fun MainActivity.col(p:ViewGroup?=null)=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;p?.addView(this)}
internal fun MainActivity.row(p:ViewGroup?=null)=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;p?.addView(this)}
internal fun MainActivity.txt(p:ViewGroup,s:String,size:Int=15,bold:Boolean=false,color:Int=navy,gravity:Int=Gravity.START)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(color);this.gravity=gravity;includeFontPadding=false;if(bold)setTypeface(if(size>=17)Typeface.SERIF else Typeface.DEFAULT,Typeface.BOLD);p.addView(this)}
internal fun MainActivity.icon(p:ViewGroup,res:Int,size:Int=24,tint:Int=navy,click:(()->Unit)?=null)=ImageView(this).apply{setImageResource(res);imageTintList=ColorStateList.valueOf(tint);scaleType=ImageView.ScaleType.CENTER_INSIDE;contentDescription="";p.addView(this,LinearLayout.LayoutParams(dp(size),dp(size)));click?.let{setOnClickListener{it()}}}
internal fun MainActivity.gap(p:ViewGroup,h:Int){p.addView(Space(this),LinearLayout.LayoutParams(1,dp(h)))}
internal fun MainActivity.card(p:ViewGroup,pad:Int=14)=col(p).apply{setPadding(dp(pad),dp(pad),dp(pad),dp(pad));background=shape(Color.WHITE,16,line);layoutParams=LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(6),0,dp(6))};elevation=dp(1).toFloat()}
internal fun MainActivity.chip(p:ViewGroup,s:String,selected:Boolean=false,click:(()->Unit)?=null)=txt(p,s,12,selected,if(selected)Color.WHITE else navy,Gravity.CENTER).apply{setPadding(dp(14),dp(8),dp(14),dp(8));background=shape(if(selected)blue else pale,20);layoutParams=LinearLayout.LayoutParams(-2,-2).apply{setMargins(0,0,dp(8),0)};click?.let{setOnClickListener{it()}}}
internal fun MainActivity.subtle(p:ViewGroup,s:String,click:()->Unit)=txt(p,s,14,true,blue,Gravity.CENTER).apply{setPadding(dp(12),dp(12),dp(12),dp(12));background=shape(pale,12);setOnClickListener{click()}}
internal fun MainActivity.primary(p:ViewGroup,s:String,click:()->Unit)=txt(p,s,15,true,Color.WHITE,Gravity.CENTER).apply{setPadding(dp(16),dp(15),dp(16),dp(15));background=shape(navy,12);setOnClickListener{click()};layoutParams=LinearLayout.LayoutParams(-1,-2).apply{setMargins(0,dp(8),0,dp(4))}}

// 重建页面时同步更新返回行为与导航状态。
internal fun MainActivity.frame(title:String,back:Boolean=false,nav:Boolean=true,backAction:(()->Unit)?=null):ScrollView{
  if(agentRenderer != null) agentModel.stop()
  agentRenderer = null
  cloudJob?.cancel()
  searchRenderer = null
  searchModel.deactivate()
  detailRenderer = null
  detailModel.deactivate()
  pageRefresh = null
  groupWork?.removeObservers(this);groupWork=null
  screen=title
  navigator.enter(title,if(back)(backAction?:{render()})else null)
  shownPhoto=null
  refreshReviewPage=null
  currentBack=if(back)(backAction?:{render()})else null
  root = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(surface)
      ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
          val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
          val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
          view.setPadding(resources.getDimensionPixelSize(R.dimen.page_padding) + bars.left, dp(6) + bars.top,
              resources.getDimensionPixelSize(R.dimen.page_padding) + bars.right, maxOf(bars.bottom, keyboard.bottom))
          insets
      }
  }
  pageHost.removeAllViews()
  pageHost.addView(root,android.widget.FrameLayout.LayoutParams(-1,-1))
  root.requestApplyInsets()
  val top=row(root).apply{setPadding(dp(4),dp(4),dp(4),dp(2))}
  if(back)icon(top,R.drawable.ic_back,24,navy,currentBack).apply{contentDescription=getString(R.string.ui_kit_text_001);setPadding(dp(11),dp(11),dp(11),dp(11));layoutParams=LinearLayout.LayoutParams(dp(48),dp(48));isClickable=true;isFocusable=true}
  txt(top,when(title){"DropZone"->getString(R.string.ui_kit_text_002);"设置与隐私"->"设置";"记忆搜索"->getString(R.string.ui_kit_text_003);else->title},if(nav)26 else 21,true).apply{layoutParams=LinearLayout.LayoutParams(0,dp(48),1f);gravity=Gravity.CENTER_VERTICAL}
  if(nav) headerAction(top,title)
  val scroll=ScrollView(this).apply{isFillViewport=true;overScrollMode=View.OVER_SCROLL_NEVER;clipToPadding=false};root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));content=col();content.setPadding(0,0,0,resources.getDimensionPixelSize(R.dimen.content_bottom_padding));scroll.addView(content)
  if(nav)bottomNav()
  return scroll
 }

internal fun MainActivity.section(title:String,count:String?=null,click:(()->Unit)?=null){val r=row(content).apply{setPadding(dp(2),dp(20),dp(2),dp(8))};txt(r,title,19,true);if(count!=null)chip(r,count);r.addView(Space(this),LinearLayout.LayoutParams(0,1,1f));if(click!=null)txt(r,getString(R.string.ui_kit_text_004),12,true).apply{setOnClickListener{click()}}}

internal fun MainActivity.empty(title:String,sub:String,click:()->Unit){val b=card(content,18).apply{background=shape(surface,16)};txt(b,title,16,true);gap(b,5);txt(b,sub,13,false,muted);gap(b,12);subtle(b,getString(R.string.ui_kit_text_005)){click()}}

// 复用资料行的摘要、图标和点击处理。
internal fun MainActivity.memoryRow(m:Memory,evidence:String?=null,parent:ViewGroup=content,back:()->Unit={render()},review:Boolean=false){
  if(!photos.accessible(m,includeUnavailable=true))return
  val r=row(parent).apply{setPadding(0,dp(10),0,dp(10));setOnClickListener{detail(m.id,evidence,back)}}
  val preview=FrameLayout(this).apply{background=shape(pale,10);layoutParams=LinearLayout.LayoutParams(dp(74),dp(74))};r.addView(preview)
  val imageSource=if(m.kind=="photo")m.takeIf{it.state!="unavailable"} else coverOf(m,review)
  if(imageSource!=null){val image=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;setPadding(dp(5),dp(5),dp(5),dp(5))};preview.addView(image,FrameLayout.LayoutParams(-1,-1));loadImage(image,imageSource.uri,dp(120))}else ImageView(this).apply{setImageResource(kindRes(m.kind));imageTintList=ColorStateList.valueOf(navy);setPadding(dp(22),dp(22),dp(22),dp(22));preview.addView(this,FrameLayout.LayoutParams(-1,-1))}
  val info=col(r).apply{setPadding(dp(12),dp(1),0,0);layoutParams=LinearLayout.LayoutParams(0,-2,1f)};txt(info,m.title,15,true);gap(info,5);txt(info,"${kindName(m.kind)} · ${sourceName(m)}",11,false,muted);gap(info,4)
  if(m.kind=="event"&&m.dateLabel.isNotBlank())txt(info,m.dateLabel,11,false,muted)
  if(m.kind!="event"||m.body.isNotBlank()||evidence!=null)txt(info,evidence?:summary(m),12,false,if(evidence==null)muted else blue)
  if(isUnsorted(m)){gap(info,5);txt(info,getString(R.string.ui_kit_text_006),10,true,blue).apply{setPadding(dp(7),dp(3),dp(7),dp(3));background=shape(pale,8);layoutParams=LinearLayout.LayoutParams(-2,-2)}}
  parent.addView(View(this).apply{setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))
 }
// 为预览加载缩略图。
internal fun MainActivity.loadImage(view: ImageView, uri: String, maxSide: Int = 800) {
  val request = Any()
  view.tag = request
  worker.execute {
   if (view.tag != request) return@execute
   val bitmap = runCatching {
    val source = ImageDecoder.createSource(contentResolver, Uri.parse(uri))
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
     val scale = maxOf(info.size.width,info.size.height) / maxSide.toFloat()
     if (scale > 1) decoder.setTargetSize((info.size.width/scale).toInt().coerceAtLeast(1),
      (info.size.height/scale).toInt().coerceAtLeast(1))
    }
   }.getOrNull()
   runOnUiThread {
    if (bitmap != null) {
     if (alive && view.isAttachedToWindow && view.tag == request) view.setImageBitmap(bitmap) else bitmap.recycle()
    }
   }
  }
 }

internal fun MainActivity.kindName(k:String)=mapOf("photo" to "照片","link" to "链接","text" to "文字","journal" to "日记","event" to "事件")[k]?:k
internal fun MainActivity.kindRes(k:String)=when(k){"photo"->R.drawable.ic_photo;"link"->R.drawable.ic_link;else->R.drawable.ic_note}
internal fun MainActivity.collectionIcon(n:String)=mapOf("人物" to getString(R.string.ui_kit_text_007),"风景" to getString(R.string.ui_kit_text_008),"建筑" to getString(R.string.ui_kit_text_009),"动物" to getString(R.string.ui_kit_text_010),"美食" to getString(R.string.ui_kit_text_011),"文字图片" to getString(R.string.ui_kit_text_012),"旅行" to getString(R.string.ui_kit_text_013),"购物" to getString(R.string.ui_kit_text_014),"学习" to getString(R.string.ui_kit_text_015),"工作" to getString(R.string.ui_kit_text_016),"重要" to "★")[n]?:getString(R.string.ui_kit_text_017)
internal fun MainActivity.sourceName(m:Memory)=when(m.kind){
  "photo"->when{
   m.manualUri.isNotEmpty()&&m.albumUri.isNotEmpty()->getString(R.string.ui_kit_text_018)
   m.albumUri.isNotEmpty()->"相册索引"
   else->getString(R.string.ui_kit_text_019)
  }
  "link"->getString(R.string.ui_kit_text_020)
  "journal"->getString(R.string.ui_kit_text_021)
  "event"->getString(R.string.ui_kit_text_022)
  else->getString(R.string.ui_kit_text_023)
 }
internal fun MainActivity.analysisStatus(state:String,subject:String)=when(state){
  "pending"->getString(R.string.ui_kit_text_024)
  "failed"->getString(R.string.ui_kit_text_025)
  else->getString(R.string.ui_kit_text_026, subject)
 }
internal fun MainActivity.summary(m:Memory)=when{m.state=="processing"->getString(R.string.ui_kit_text_027);m.state=="partial"->getString(R.string.ui_kit_text_028);m.state=="failed"->getString(R.string.ui_kit_text_029);m.state=="unavailable"->getString(R.string.ui_kit_text_030);m.body.isNotBlank()->m.body.take(60);m.ocr.isNotBlank()->m.ocr.take(60);m.labels.isNotBlank()->m.labels.take(60);m.uri.isNotBlank()&&m.kind=="link"->m.uri.take(60);else->m.date}
internal fun MainActivity.toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
