package ru.itmo.clothesadvisor.adapter.persistence.capsule

import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.Repository

internal interface CapsuleItemRepository : Repository<CapsuleItem, CapsuleItemId>, CapsuleItemBatchInsert {
    @Query("SELECT * FROM capsule_item WHERE capsule_id IN (:capsuleIds) ORDER BY position")
    fun findRows(capsuleIds: Collection<Long>): List<CapsuleItem>
}
