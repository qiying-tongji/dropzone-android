// 云端交互：先逐条选择，再完整预览实际文本和图片；取消即丢弃本次授权。
package com.bitocean.dropzone

import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.widget.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

internal fun MainActivity.chooseCloudEvidence() {
    val id = agentModel.state.value.id ?: return
    cloudJob?.cancel()
    cloudJob = lifecycleScope.launch {
        try {
            val choices = withContext(Dispatchers.IO) { cloudEnhancement.choices(id) }
            if(choices.isEmpty()) { toast(getString(R.string.agent_no_evidence)); return@launch }
            val form = col().apply { setPadding(dp(18),dp(8),dp(18),dp(8)) }
            txt(form,getString(R.string.cloud_select_notice),14)
            val selectedIds = mutableSetOf<String>()
            val filter = EditText(this@chooseCloudEvidence).apply { setHint(R.string.cloud_filter); setSingleLine() }
            form.addView(filter)
            val list = col(form)
            fun showChoices(term: String) {
                list.removeAllViews()
                choices.filter { term.isBlank() || it.text.contains(term,true) || it.source.contains(term,true) }
                    .take(50).forEach { evidence ->
                        list.addView(CheckBox(this@chooseCloudEvidence).apply {
                            text = "[" + evidence.ref.id + "] " + evidence.source + "\n" + evidence.text.take(160)
                            isChecked = evidence.ref.id in selectedIds
                            setOnCheckedChangeListener { _, checked ->
                                if(checked) selectedIds.add(evidence.ref.id) else selectedIds.remove(evidence.ref.id)
                            }
                        })
                    }
            }
            showChoices("")
            filter.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) = Unit
                override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) { showChoices(s.toString()) }
            })
            val pictures = CheckBox(this@chooseCloudEvidence).apply { setText(R.string.cloud_include_pictures) }
            form.addView(pictures)
            val dialog = AlertDialog.Builder(this@chooseCloudEvidence).setTitle(R.string.cloud_choose)
                .setView(ScrollView(this@chooseCloudEvidence).apply { addView(form) })
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.cloud_preview,null).create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val selected = selectedIds.toSet()
                    if(selected.isEmpty()) { toast(getString(R.string.cloud_select_one)); return@setOnClickListener }
                    if(selected.size > 10) { toast(getString(R.string.cloud_select_limit)); return@setOnClickListener }
                    dialog.dismiss()
                    val query = agentModel.state.value.lines.filter { it.user }.takeLast(4).joinToString("\n") { it.text }
                    cloudJob = lifecycleScope.launch {
                        try {
                            val preview = withContext(Dispatchers.IO) { cloudEnhancement.prepare(id,query,selected,pictures.isChecked) }
                            val content = col().apply { setPadding(dp(18),dp(8),dp(18),dp(8)) }
                            txt(content,preview.summary + "\n" + getString(R.string.cloud_bytes,preview.bytes),14,true)
                            txt(content,preview.content,14).setTextIsSelectable(true)
                            preview.images.forEach { bytes ->
                                content.addView(ImageView(this@chooseCloudEvidence).apply {
                                    setImageBitmap(BitmapFactory.decodeByteArray(bytes,0,bytes.size));adjustViewBounds=true
                                    contentDescription=getString(R.string.cloud_picture_preview)
                                },LinearLayout.LayoutParams(-1,-2))
                            }
                            var confirmed = false
                            AlertDialog.Builder(this@chooseCloudEvidence).setTitle(R.string.cloud_preview)
                                .setView(ScrollView(this@chooseCloudEvidence).apply { addView(content) })
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(R.string.cloud_confirm) { _, _ ->
                                    confirmed = true
                                    val token = agentModel.beginCloud()
                                    cloudJob = lifecycleScope.launch {
                                        try {
                                            toast(getString(R.string.cloud_working))
                                            withContext(Dispatchers.IO) { cloudEnhancement.approve(preview.id) }
                                            agentModel.appendCloud(cloudEnhancement.send(preview.id), id, token)
                                        } catch(cancelled: CancellationException) { throw cancelled }
                                        catch(failure: Exception) { toast(failure.message ?: getString(R.string.cloud_failed)) }
                                        finally { agentModel.cloudFinished(token); cloudEnhancement.revoke(preview.id) }
                                    }
                                }.setOnDismissListener { if(!confirmed) cloudEnhancement.revoke(preview.id) }.show()
                        } catch(cancelled: CancellationException) { throw cancelled }
                        catch(failure: Exception) { toast(failure.message ?: getString(R.string.cloud_failed)) }
                    }
                }
            }
            dialog.show()
        } catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { toast(getString(R.string.cloud_failed)) }
    }
}
