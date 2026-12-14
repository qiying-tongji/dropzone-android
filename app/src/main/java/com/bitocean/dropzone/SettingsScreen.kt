// 管理相册、识别与本地数据选项。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.settings(){tab="设置"
  frame("设置与隐私")
  txt(content,"让记忆，以你喜欢的方式留下。",13,false,muted)
  section("相册")
  settingRow("手动添加照片","只读取你明确选择的照片"){pick()}
  settingRow("索引整个相册",if(photos.albumActive())"已开启 · 全部照片" else if(photos.partialPermission())"仅部分授权 · 全库未开启" else "未开启"){enableAlbum()}
  if(prefs.getBoolean("album",false)){settingRow("刷新相册索引",albumProgress.ifBlank{"检查新增或失效的照片"}){scan(true)}
  settingRow("关闭全相册索引","移除自动登记的条目"){disableAlbum()}}
  section("本地识别")
  settingRow("照片文字与画面识别",if(prefs.getBoolean("ocr",false))"已开启" else "未开启"){if(prefs.getBoolean("ocr",false))disableOcr()else consentOcr{visibleItems().filter{it.kind=="photo"&&(it.ocr.isBlank()||it.labels.isBlank())}.forEach{ocr(it.id)}
  settings()}}
  settingRow("清除识别结果","保留照片引用"){clearOcr()}
  settingRow("周年回顾",if(prefs.getBoolean("review",true))"已开启" else "已关闭"){prefs.edit().putBoolean("review",!prefs.getBoolean("review",true)).apply()
  settings()}
  section("数据")
  settingRow("恢复排除的照片","下次扫描时重新加入"){db.writableDatabase.execSQL("DELETE FROM excluded")
  if(photos.albumActive())scan(true)
  toast("已恢复排除记录")}
  txt(content,"清空资料库",14,true,red).apply{setPadding(dp(12),dp(16),dp(12),dp(16))
  background=shape(Color.rgb(255,244,244),12)
  setOnClickListener{confirmClear()}}}
// 统一设置项的说明和操作入口。
internal fun MainActivity.settingRow(title:String,sub:String,click:()->Unit){val r=row(content).apply{setPadding(dp(4),dp(9),dp(4),dp(9))
  setOnClickListener{click()}}
  val info=col(r).apply{layoutParams=LinearLayout.LayoutParams(0,-2,1f)}
  txt(info,title,14,false)
  gap(info,5)
  txt(info,sub,12,false,muted)
  txt(r,"›",26,false,muted)
  content.addView(View(this).apply{setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))}
