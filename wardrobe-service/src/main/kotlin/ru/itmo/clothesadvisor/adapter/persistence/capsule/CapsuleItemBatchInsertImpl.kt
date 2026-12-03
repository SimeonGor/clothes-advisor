package ru.itmo.clothesadvisor.adapter.persistence.capsule

import org.springframework.jdbc.core.JdbcTemplate

internal class CapsuleItemBatchInsertImpl(private val jdbc: JdbcTemplate) : CapsuleItemBatchInsert {
    override fun insertAll(items: Iterable<CapsuleItem>) {
        val rows = items.map { arrayOf<Any>(it.id.capsuleId, it.id.wardrobeItemId, it.position) }
        if (rows.isNotEmpty()) {
            jdbc.batchUpdate(
                "INSERT INTO capsule_item (capsule_id, wardrobe_item_id, position) VALUES (?, ?, ?)",
                rows,
            )
        }
    }
}
