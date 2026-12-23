package com.instagrum.local.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.*

// Totals live in the counters. Only the recent named sample needs duplicate suppression.
internal const val ID_WINDOW = 1024
internal fun Set<String>.recent(): Set<String> = if (size <= ID_WINDOW) this else
    asSequence().drop(size - ID_WINDOW).toCollection(LinkedHashSet(ID_WINDOW))

// Old profiles can contain millions of IDs. Read the same JSON array, retaining only
// a bounded window even during decoding (before migration can run).
internal object RecentIds : KSerializer<Set<String>> {
    private val delegate = SetSerializer(String.serializer())
    override val descriptor = delegate.descriptor
    override fun serialize(encoder: Encoder, value: Set<String>) = delegate.serialize(encoder, value.recent())
    override fun deserialize(decoder: Decoder): Set<String> = decoder.decodeStructure(descriptor) {
        val ids = linkedSetOf<String>()
        while (true) {
            val index = decodeElementIndex(descriptor)
            if (index == CompositeDecoder.DECODE_DONE) break
            ids.add(decodeStringElement(descriptor, index))
            if (ids.size > ID_WINDOW) ids.remove(ids.first())
        }
        ids
    }
}
