// 提供列表与带封面的卡片选择器。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*

internal data class PickOption(
  val key: String, val tab: String, val label: String, val photo: Memory? = null, val caption: String = label, val faceBounds: String? = null
 )

internal fun MainActivity.pickOption(item: Memory): PickOption {
  val category = when (item.kind) {
   "photo" -> "照片"
   "event" -> "事件"
   else -> getString(R.string.picker_dialog_text_001)
  }
  val photo = if (item.kind == "photo") item else coverOf(item)
  val caption = if (item.kind == "photo") item.occurredDate.ifBlank { getString(R.string.picker_dialog_text_002) } else item.title
  return PickOption(item.id.toString(), category, item.title, photo, caption)
 }

internal fun MainActivity.pickCards(title: String, options: List<PickOption>, selected: Set<String>,
                       single: Boolean = false, save: (Set<String>) -> Unit) {
  val chosen = selected.toMutableSet()
  val panel = col().apply { setPadding(dp(16), dp(10), dp(16), dp(6)) }
  val pages = linkedMapOf<String,List<PickOption>>()
  if(!single && options.any { it.key in chosen }) pages["已选"]=options.filter { it.key in chosen }
  pages.putAll(options.groupBy { it.tab })
  val tabs = row()
  if (pages.size > 1) panel.addView(HorizontalScrollView(this).apply {
   isHorizontalScrollBarEnabled = false
   addView(tabs)
  })
  val grid = GridView(this).apply {
   numColumns = 3
   verticalSpacing = dp(8)
   horizontalSpacing = dp(8)
   layoutParams = LinearLayout.LayoutParams(-1, minOf(dp(450), (resources.displayMetrics.heightPixels * .55f).toInt()))
  }
  panel.addView(grid)
  val dialog = AlertDialog.Builder(this).setTitle(title).setView(panel)
   .setNegativeButton(getString(R.string.detail_screen_text_020),null).apply {
    if (!single) setPositiveButton(getString(R.string.detail_screen_text_021)) { _,_ -> save(chosen) }
   }.create()

  fun show(page: String) {
   tabs.removeAllViews()
   for (name in pages.keys) chip(tabs, name, name == page) { if(name=="已选")pages[name]=options.filter { it.key in chosen };show(name) }
   val entries = pages[page].orEmpty()
   grid.adapter = object : BaseAdapter() {
    override fun getCount() = entries.size
    override fun getItem(position: Int) = entries[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
     val option = getItem(position)
     val cell = recycled as? LinearLayout ?: col().apply {
      layoutParams = AbsListView.LayoutParams(-1, dp(116))
      val preview = FrameLayout(this@pickCards)
      addView(preview, LinearLayout.LayoutParams(-1, dp(89)))
      preview.addView(ImageView(this@pickCards).apply {
       scaleType = ImageView.ScaleType.CENTER_CROP
      }, FrameLayout.LayoutParams(-1,-1))
      val check = TextView(this@pickCards).apply {
       text = "✓"
       gravity = Gravity.CENTER
       setTextColor(Color.WHITE)
       background = shape(blue, 12)
      }
      preview.addView(check, FrameLayout.LayoutParams(dp(24),dp(24),Gravity.TOP or Gravity.END))
      txt(this,"",11,false,muted,Gravity.CENTER).apply {
       maxLines=1
       ellipsize=android.text.TextUtils.TruncateAt.END
      }
     }
     val preview = cell.getChildAt(0) as FrameLayout
     val image = preview.getChildAt(0) as ImageView
     preview.background = shape(pale, 10)
     preview.clipToOutline = true
     image.tag = null
     image.setImageDrawable(null)
     if (option.photo != null) {
      image.setPadding(0,0,0,0)
      image.clearColorFilter()
      if (option.faceBounds == null) loadImage(image, option.photo.uri, dp(180))
      else loadFaceCrop(image,option.photo,option.faceBounds)
     } else {
      image.setPadding(dp(24),dp(24),dp(24),dp(24))
      image.scaleType = ImageView.ScaleType.FIT_CENTER
      image.setImageResource(R.drawable.ic_collection)
      image.setColorFilter(muted)
     }
     if (option.photo != null) image.scaleType = ImageView.ScaleType.CENTER_CROP
     (cell.getChildAt(1) as TextView).text = option.caption
     val checked = option.key in chosen
     preview.getChildAt(1).visibility = if (checked) View.VISIBLE else View.INVISIBLE
     cell.contentDescription = option.label + if (checked) getString(R.string.picker_dialog_text_003) else ""
     cell.setOnClickListener {
      if (single) {
       dialog.dismiss()
       save(setOf(option.key))
      } else {
       if (!chosen.add(option.key)) chosen.remove(option.key)
       dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.text="保存（"+chosen.size+"）"
       notifyDataSetChanged()
      }
     }
     return cell
    }
   }
  }

  if (pages.isEmpty()) txt(panel,getString(R.string.picker_dialog_text_004),14,false,muted)
  show(options.firstOrNull { single && it.key in chosen }?.tab ?: pages.keys.firstOrNull().orEmpty())
  dialog.show()
  if(!single) dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.text="保存（"+chosen.size+"）"
 }

internal fun MainActivity.showFaceCover(parent: LinearLayout, groupId: Long, visible: Map<Long,Memory>, size: Int) {
  val cover = uiExtras.faceCovers(groupId).firstOrNull { it.item in visible }
  val source = cover?.let { visible[it.item] }
  val image = ImageView(this).apply {
   contentDescription = if (cover == null) getString(R.string.picker_dialog_text_005) else getString(R.string.picker_dialog_text_006)
   scaleType = ImageView.ScaleType.CENTER_CROP
   background = shape(pale, size / 2)
   clipToOutline = true
   layoutParams = LinearLayout.LayoutParams(dp(size),dp(size)).apply { marginEnd = dp(12) }
   setImageResource(R.drawable.ic_profile)
   setColorFilter(muted)
   setPadding(dp(size/4),dp(size/4),dp(size/4),dp(size/4))
  }
  parent.addView(image)
  if (cover == null || source == null) return
  loadFaceCrop(image,source,cover.bounds)
 }

// 按人脸范围裁切预览，不修改原始照片。
private fun MainActivity.loadFaceCrop(image: ImageView, source: Memory, encodedBounds: String) {
  val bounds = encodedBounds.split(',').mapNotNull(String::toFloatOrNull)
  if (bounds.size != 4 || bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) return
  val request = Any()
  image.tag = request
  worker.execute {
   if (image.tag != request) return@execute
   val crop = runCatching {
    val original = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, Uri.parse(source.uri))) { decoder, info, _ ->
     val sample = (maxOf(info.size.width, info.size.height) + 1599) / 1600
     decoder.setTargetSampleSize(sample)
     decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    try {
     val centerX = (bounds[0] + bounds[2]) * original.width / 2
     val centerY = (bounds[1] + bounds[3]) * original.height / 2
     val length = (maxOf((bounds[2] - bounds[0]) * original.width, (bounds[3] - bounds[1]) * original.height) * 1.25f)
      .toInt().coerceIn(1, minOf(original.width, original.height))
     val left = (centerX - length / 2f).toInt().coerceIn(0, original.width - length)
     val top = (centerY - length / 2f).toInt().coerceIn(0, original.height - length)
     val edge = minOf(length, 256)
     Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888).apply {
      Canvas(this).drawBitmap(original, Rect(left, top, left + length, top + length),
       Rect(0, 0, edge, edge), Paint(Paint.FILTER_BITMAP_FLAG))
     }
    } finally { original.recycle() }
   }.getOrNull()
   runOnUiThread {
    if (crop != null) {
     if (!alive || image.tag != request || !image.isAttachedToWindow || !PhotoGroupingWorker.enabled(this,PhotoGroupingWorker.FACE) || !photos.accessible(source)) crop.recycle()
     else {
      image.clearColorFilter()
      image.setPadding(0,0,0,0)
      image.setImageBitmap(crop)
     }
    }
   }
  }
 }

internal fun MainActivity.groupOption(kind: String, group: PhotoGroup, visible: Map<Long,Memory>): PickOption {
  val cover = if (kind == PhotoGroupingWorker.FACE) uiExtras.faceCovers(group.id).firstOrNull { it.item in visible } else null
  val photo = if (kind == PhotoGroupingWorker.FACE) cover?.let { visible[it.item] }
   else uiExtras.members(group.id).firstNotNullOfOrNull { visible[it] }
  return PickOption(group.id.toString(),getString(R.string.photo_group_screen_text_027),groupName(kind,group),photo,faceBounds=cover?.bounds)
 }
