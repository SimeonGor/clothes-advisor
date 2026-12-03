package ru.itmo.clothesadvisor.adapter.persistence.outfit


internal interface OutfitItemBatchInsert {
    fun insertAll(items: Iterable<OutfitItem>)
}
