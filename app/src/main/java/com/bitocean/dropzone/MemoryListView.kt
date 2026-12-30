// 可复用的虚拟化资料列表：按主键比对，只创建可见行。
package com.bitocean.dropzone

import android.view.ViewGroup
import android.view.View.MeasureSpec
import android.widget.ImageView
import android.widget.PopupMenu
import androidx.recyclerview.widget.GridLayoutManager
import android.widget.LinearLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

internal data class MemoryListRow(val item: Memory, val evidence: String? = null,
    val related: Boolean = false, val review: Boolean = false, val cover: Memory? = null)

internal class MemoryListController(
    private val activity: MainActivity, parent: LinearLayout,
    private val open: (MemoryListRow, Boolean) -> Unit,
    private val back: () -> Unit = { activity.render() },
    private val anchor: Pair<Int, Int> = 0 to 0,
    private val scrolled: (Int, Int) -> Unit = { _, _ -> }
) {
    val view = RecyclerView(activity)
    private var manager: LinearLayoutManager = LinearLayoutManager(activity)
    private var gallery = false
    private var restored = false
    private var restoreAnchor = anchor
    private val adapter = object : ListAdapter<MemoryListRow, Holder>(DIFF) {
        override fun getItemId(position:Int)=getItem(position).item.id
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            Holder(LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL
                layoutParams=RecyclerView.LayoutParams(-1,-2) })
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = getItem(position)
            holder.root.removeAllViews()
            if (gallery && row.item.kind=="photo") {
                val item=row.item
                // 由容器保证方形网格，图片控件保留系统的测量和裁剪逻辑。
                val square=object:android.widget.FrameLayout(activity) {
                    override fun onMeasure(width:Int,height:Int) {
                        val side=MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width),MeasureSpec.EXACTLY)
                        super.onMeasure(side,side)
                    }
                }
                val tile=ImageView(activity).apply {
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    contentDescription=photoTitle(item)+" "+item.photoDate()
                    setBackgroundColor(activity.pale)
                    setImageResource(R.drawable.ic_photo)
                    setOnClickListener { open(row,false) }
                }
                val gap=activity.dp(1)
                square.addView(tile,-1,-1)
                holder.root.addView(square,LinearLayout.LayoutParams(-1,-2).apply { setMargins(gap,gap,gap,gap) })
                if(item.state!="unavailable" && activity.photos.accessible(item))
                    activity.loadImage(tile,item.uri,activity.dp(165))
                return
            }
            activity.memoryRow(row.item,parent=holder.root,back=back,review=row.review)
            holder.root.getChildAt(0)?.setOnClickListener { open(row,false) }
            row.evidence?.takeUnless { row.item.kind=="photo" }?.let {
                activity.txt(holder.root,it,12,false,activity.blue).apply {
                    setPadding(activity.dp(10),activity.dp(8),activity.dp(10),activity.dp(8))
                    setOnClickListener { open(row,false) }
                }
            }
            if(row.related) activity.subtle(holder.root,activity.getString(R.string.related_event)) { open(row,true) }
        }
        override fun onViewRecycled(holder: Holder) {
            holder.root.removeAllViews()
        }
    }

    init {
        adapter.setHasStableIds(true)
        view.layoutManager=manager
        view.adapter=adapter
        view.itemAnimator=null
        view.isNestedScrollingEnabled=true
        parent.addView(view,LinearLayout.LayoutParams(-1,
            activity.dp((activity.resources.configuration.screenHeightDp-300).coerceAtLeast(240))))
        view.addOnScrollListener(object:RecyclerView.OnScrollListener() {
            override fun onScrolled(recycler:RecyclerView,dx:Int,dy:Int) {
                if(restored) {
                    val index=manager.findFirstVisibleItemPosition().coerceAtLeast(0)
                    scrolled(index,manager.findViewByPosition(index)?.top ?: 0)
                }
            }
        })
    }
    fun enableGallery() {
        gallery=true
        val columns=if(activity.resources.configuration.screenWidthDp>=600) 5 else 3
        manager=GridLayoutManager(activity,columns).apply {
            spanSizeLookup=object:GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position:Int)=
                    if(adapter.currentList.getOrNull(position)?.item?.kind=="photo") 1 else columns
            }
        }
        view.layoutManager=manager
    }
    fun submit(rows: List<MemoryListRow>) {
        if(rows.isEmpty() && adapter.currentList.isNotEmpty() && restored) {
            val index=manager.findFirstVisibleItemPosition().coerceAtLeast(0)
            restoreAnchor=index to (manager.findViewByPosition(index)?.top ?: 0)
            restored=false
        }
        adapter.submitList(rows.map {
            if(gallery && it.item.kind=="photo") {
                // 网格只按可见字段更新，文字识别和标签变更不重建缩略图。
                it.copy(item=it.item.copy(ocr="",labels="",labelsEn="",ocrRegions="",
                    ocrState="",labelState="",state=if(it.item.state=="unavailable") "unavailable" else "ready"))
            } else it.copy(cover=activity.coverOf(it.item,it.review))
        }) {
            if(!restored && rows.isNotEmpty()) {
                manager.scrollToPositionWithOffset(restoreAnchor.first.coerceIn(0,rows.lastIndex),restoreAnchor.second)
                restored=true
            }
        }
    }
    class Holder(val root: LinearLayout): RecyclerView.ViewHolder(root)
    companion object {
        private val DIFF=object:DiffUtil.ItemCallback<MemoryListRow>() {
            override fun areItemsTheSame(old:MemoryListRow,new:MemoryListRow)=old.item.id==new.item.id
            override fun areContentsTheSame(old:MemoryListRow,new:MemoryListRow)=old==new
        }
    }
}

internal fun MainActivity.memoryList(items:List<Memory>,parent:LinearLayout=content,
    back:()->Unit={render()},review:Boolean=false,refreshItems:(()->List<Memory>)?=null) {
    var current=items
    val gallery=!review && items.any { it.kind=="photo" }
    val options=listOf("最新在前","最早在前","最近添加")
    var order=prefs.getInt("gallery_order",0).coerceIn(0,2)
    val sort=if(gallery) row(parent).let { bar ->
        txt(bar,"共 "+items.size+" 项",13,false,muted).layoutParams=LinearLayout.LayoutParams(0,-2,1f)
        bar.gravity=android.view.Gravity.END
        txt(bar,options[order]+"  ▾",13,true,navy).apply {
            minHeight=dp(44)
            gravity=android.view.Gravity.CENTER
            setPadding(dp(12),0,dp(10),0)
        }
    } else null
    val list=MemoryListController(this,parent,{ row,_ -> detail(row.item.id,back=back) },back)
    if(gallery) list.enableGallery()
    fun populate() {
        val byDate=compareBy<Memory> { it.occurredDate.ifBlank { it.date.ifBlank { it.addedDate } } }.thenBy { it.id }
        val sorted=when {
            !gallery -> current
            order==2 -> current.sortedByDescending { it.id }
            order==1 -> current.sortedWith(byDate)
            else -> current.sortedWith(byDate.reversed())
        }
        list.submit(sorted.map { MemoryListRow(it,review=review) })
    }
    sort?.setOnClickListener { anchor ->
        PopupMenu(this,anchor).apply {
            options.forEachIndexed { index,label -> menu.add(0,index,0,label) }
            setOnMenuItemClickListener {
                order=it.itemId
                prefs.edit().putInt("gallery_order",order).apply()
                sort.text=options[order]+"  ▾"
                populate()
                list.view.scrollToPosition(0)
                true
            }
            show()
        }
    }
    populate()
    if(gallery && refreshItems!=null) {
        val rebuild=pageRefresh
        val reminders=uiExtras.remindersRows
        pageRefresh={
            val latest=refreshItems()
            if(!list.view.isAttachedToWindow || latest.size!=current.size ||
               latest.none { it.kind=="photo" } || reminders!=uiExtras.remindersRows) {
                rebuild?.invoke()
            } else {
                current=latest
                populate()
            }
        }
    }
}
