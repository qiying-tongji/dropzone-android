// 可复用的虚拟化资料列表：按主键比对，只创建可见行。
package com.bitocean.dropzone

import android.view.ViewGroup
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
    private val manager = LinearLayoutManager(activity)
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
            activity.memoryRow(row.item,parent=holder.root,back=back,review=row.review)
            holder.root.getChildAt(0)?.setOnClickListener { open(row,false) }
            row.evidence?.let {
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
    fun submit(rows: List<MemoryListRow>) {
        if(rows.isEmpty() && adapter.currentList.isNotEmpty() && restored) {
            val index=manager.findFirstVisibleItemPosition().coerceAtLeast(0)
            restoreAnchor=index to (manager.findViewByPosition(index)?.top ?: 0)
            restored=false
        }
        adapter.submitList(rows.map { it.copy(cover=activity.coverOf(it.item,it.review)) }) {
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
    back:()->Unit={render()},review:Boolean=false) {
    MemoryListController(this,parent,{ row,_ -> detail(row.item.id,back=back) },back)
        .submit(items.map { MemoryListRow(it,review=review) })
}
