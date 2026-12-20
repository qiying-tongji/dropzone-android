package com.bitocean.dropzone

import java.time.LocalDate
import org.junit.Test

class ReviewAndCollectionTest {
    private val photo=Memory(1,"photo","现场照","","uri","2025-01-01","","","ready",false,false,"","",
        occurredDate="2024-12-31",addedDate="2025-01-01")
    private val event=photo.copy(id=2,kind="event",eventEndDate="2025-01-02")
    private val diary=photo.copy(id=3,kind="journal",journalTarget=1L)
    private fun today(items:List<Memory>,date:String="2025-12-31") =
        MemoryReview.anniversary(items,LocalDate.parse(date),mapOf(2L to listOf(1L))).map { it.id }.toSet()

    @Test fun dateBasisAndMissingDate() {
        val items=listOf(photo,event,photo.copy(id=4,occurredDate=""),photo.copy(id=5,occurredDate="2024-02-30"))
        check(MemoryReview.yearly(items,2024,MemoryReview.Basis.OCCURRED).size==2)
        check(MemoryReview.yearly(items,2025,MemoryReview.Basis.ADDED).size==4)
        check(MemoryReview.yearly(items,2025,MemoryReview.Basis.OCCURRED).isEmpty())
        check(today(items,"2024-12-31").isEmpty())
    }

    @Test fun leapDayOnlyOnActualAnniversary() {
        val items=listOf(photo.copy(occurredDate="2024-02-29"))
        check(today(items,"2025-02-28").isEmpty() && today(items,"2025-03-01").isEmpty())
        check(today(items,"2028-02-29")==setOf(1L))
    }

    @Test fun inaccessibleParentCannotHideDiary() {
        check(today(listOf(photo,event,diary))==setOf(2L))
        for (items in listOf(listOf(event,diary),listOf(event,diary,photo.copy(hidden=true)),
            listOf(event,diary,photo.copy(state="unavailable")))) {
            check(today(items)==setOf(2L,3L))
        }
        check(today(listOf(event,diary.copy(journalTarget=2L)))==setOf(2L))
    }

    @Test fun collectionMembership() {
        val vacation=photo.copy(labelsEn="Vacation 93% · Sky 82%")
        val kitten=photo.copy(id=4,labelsEn="Cat 99%")
        val tagged=diary.copy(tags="旅行，工作")
        val all=listOf(vacation,kitten,tagged)
        check(matchingCollection("动物",all)==listOf(kitten))
        check(matchingCollection("风景",all)==listOf(vacation))
        check(matchingCollection("旅行",all)==listOf(tagged))
        check(matchingCollection("旅行",listOf(tagged.copy(tags="工作"))).isEmpty())
        check(matchingCollection("文字图片",listOf(photo.copy(ocr="票根"))).size==1)
        check(matchingCollection("动物",listOf(kitten.copy(state="unavailable"))).isEmpty())
    }
}
