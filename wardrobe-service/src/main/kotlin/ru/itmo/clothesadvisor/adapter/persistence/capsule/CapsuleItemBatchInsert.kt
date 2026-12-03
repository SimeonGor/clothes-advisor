package ru.itmo.clothesadvisor.adapter.persistence.capsule


internal interface CapsuleItemBatchInsert {
    fun insertAll(items: Iterable<CapsuleItem>)
}
