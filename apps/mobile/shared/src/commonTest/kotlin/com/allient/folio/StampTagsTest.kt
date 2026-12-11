package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StampTagsTest {
    private fun find(query: String, names: (Stamps.Stamp) -> String = { it.id.replace('-', ' ') }) =
        rankStampMatches(query, Stamps.all, { listOf(names(it), it.group) }, { StampTags.tagsOf(it.id) }).map { it.id }

    @Test fun everyStampHasTagsAndEveryTagIdIsAStamp() {
        val ids = Stamps.all.map { it.id }.toSet()
        val untagged = ids.filter { StampTags.tags[it].isNullOrEmpty() }
        assertTrue(untagged.isEmpty(), "stamps without tags: $untagged")
        val unknown = StampTags.tags.keys + StampTags.emoji.keys - ids
        assertTrue(unknown.isEmpty(), "tags for unknown stamps: $unknown")
        StampTags.tags.forEach { (id, t) -> assertTrue(t.size in 3..10 && t.all { it == it.lowercase() }, "$id has odd tags: $t") }
    }

    @Test fun boneAndBreakFindTheFractures() {
        val fractures = setOf("fracture-transverse", "fracture-oblique", "fracture-spiral", "fracture-comminuted")
        assertTrue(find("bone").containsAll(fractures))
        assertTrue(find("break").containsAll(fractures))
        assertTrue(find("broken").containsAll(fractures))
    }

    @Test fun heartAndBedFindTheirStamps() {
        assertTrue("heart" in find("heart"))
        assertTrue(find("bed").containsAll(listOf("bed", "double-bed")))
        assertTrue(find("circuit").containsAll(listOf("resistor", "battery")))
    }

    @Test fun nameMatchesComeBeforeTagMatches() {
        val result = find("heart")
        // "cardiology" is a tag of heart-chambers only; heart-shape matches by name, so it comes before tag-only matches.
        assertTrue(result.indexOf("heart-shape") < result.indexOf("ecg-complex"), result.toString())
        assertEquals(listOf("alpha", "beta"), rankStampMatches("x", listOf("beta", "alpha"), { listOf(if (it == "alpha") "x" else "") }, { listOf(if (it == "beta") "x" else "") }))
    }

    @Test fun exactNameStillFindsItFirst() {
        assertEquals("resistor", find("resistor").first())
        assertEquals("bed", find("bed").first { it == "bed" })
    }

    @Test fun everyQueryWordMustMatch() {
        assertTrue("fracture-spiral" in find("bone spiral"))
        assertTrue(find("bone zebra").isEmpty())
    }

    @Test fun linkedEmojiKeywordsCanBeUsedAsTagTexts() {
        // The host adds the CLDR keywords of the linked emoji (here Spanish) to the tag texts.
        val rank = stampMatchRank("hueso", listOf("Fractura"), StampTags.tagsOf("fracture-spiral") + "hueso huesos esqueleto")
        assertEquals(1, rank)
        assertEquals(null, stampMatchRank("hueso", listOf("Fractura"), StampTags.tagsOf("fracture-spiral")))
    }
}
