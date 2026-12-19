// 旧页面使用不可变读模型，所有 SQL 与扩展表查询均在后台完成。
package com.bitocean.dropzone

internal data class ExtrasReadModel(
    val themeRows: List<Pair<Long, String>> = emptyList(),
    val marks: List<Milestone> = emptyList(),
    val linkRows: Map<Long, Set<Long>> = emptyMap(),
    val collectionRows: Map<Long, Set<String>> = emptyMap(),
    val remindersRows: List<Reminder> = emptyList(),
    val groupsRows: Map<String, List<PhotoGroup>> = emptyMap(),
    val memberRows: Map<Long, Set<Long>> = emptyMap(),
    val coverRows: Map<Long, List<FaceCover>> = emptyMap(),
    val attachments: Map<Long, List<Long>> = emptyMap()
) {
    fun themes() = themeRows
    fun milestones(theme: Long) = marks.filter { it.theme == theme }
    fun milestone(id: Long) = marks.firstOrNull { it.id == id }
    fun links(id: Long) = linkRows[id].orEmpty()
    fun collectionLinks(id: Long) = collectionRows[id].orEmpty()
    fun reminders() = remindersRows
    fun reminder(target: ReminderTarget) = remindersRows.firstOrNull { it.target == target }
    fun groups(kind: String) = groupsRows[kind].orEmpty()
    fun members(id: Long) = memberRows[id].orEmpty()
    fun faceCovers(id: Long) = coverRows[id].orEmpty()
    fun material(mark: Milestone, visible: List<Memory>, collections: Set<Long>): List<Memory> {
        if (mark.byDate) return visible.filter { it.kind == "photo" && it.occurredDate == mark.day.toString() }
        val selected = links(mark.id) + collections
        val ids = selected + visible.filter { it.id in selected && it.kind == "event" }.flatMap { attachments[it.id].orEmpty() }
        val photos = visible.filter { it.id in ids && it.kind == "photo" }.mapTo(hashSetOf()) { it.id }
        return visible.filter { it.id in ids || it.kind == "journal" && it.journalTarget in photos }
    }
}

internal data class UiDataSnapshot(
    val items: List<Memory> = emptyList(),
    val attachments: Map<Long, List<Long>> = emptyMap(),
    val extras: ExtrasReadModel = ExtrasReadModel()
) {
    private val byId = items.associateBy { it.id }
    fun get(id: Long) = byId[id]
    fun members(id: Long) = attachments[id].orEmpty().mapNotNull(byId::get)
    fun journalsFor(id: Long) = items.filter { it.kind == "journal" && it.journalTarget == id }
}

internal class UiDataRepository(private val store: Store, private val photos: PhotoLibrary) {
    fun load(): UiDataSnapshot {
        val database = store.readableDatabase
        database.beginTransaction()
        try {
            val grants = photos.manualGrants()
            val items = store.all().filter { photos.accessible(it, grants, includeUnavailable = true) }
            val ids = items.mapTo(hashSetOf()) { it.id }
            val attachments = store.attachmentIds().filterKeys { it in ids }
                .mapValues { (_, members) -> members.filter { it in ids } }
            val extras = MemoryExtras(store)
            val themes = extras.themes()
            val marks = themes.flatMap { extras.milestones(it.first) }
            val groups = listOf("face", "place").associateWith(extras::groups)
            val allGroups = groups.values.flatten()
            val model = ExtrasReadModel(themes, marks, marks.associate { it.id to extras.links(it.id) },
                marks.associate { it.id to extras.collectionLinks(it.id) }, extras.reminders(), groups,
                allGroups.associate { it.id to extras.members(it.id) },
                groups["face"].orEmpty().associate { it.id to extras.faceCovers(it.id) }, attachments)
            database.setTransactionSuccessful()
            return UiDataSnapshot(items, attachments, model)
        } finally {
            database.endTransaction()
        }
    }
}
