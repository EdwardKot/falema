package local.collage.workspace.pairingassist

import local.collage.workspace.composition.PhotoSlot
import kotlin.random.Random

/**
 * Pure Kotlin random pairing algorithm aligned with macOS RandomPairing.swift.
 * Prefers unused photos, avoids repeating the previous combination, and preserves pinned slot.
 */
object RandomPairing {
    fun propose(
        slots: List<PhotoSlot>,
        keepingSlotId: String?,
        candidates: List<String>,
        usage: Map<String, Int>,
        excludingPrevious: Map<String, String> = emptyMap(),
        random: Random = Random.Default,
    ): Map<String, String>? {
        val targets = slots.filter { it.id != keepingSlotId }
        val fixedAsset = slots.firstOrNull { it.id == keepingSlotId }?.assetId
        val available = candidates.distinct().filterNot { it == fixedAsset }
        if (targets.isEmpty() || available.size < targets.size) return null

        val previousValues = excludingPrevious.values.toSet()
        fun priority(assetId: String): Int =
            (if ((usage[assetId] ?: 0) > 0) 2 else 0) +
                (if (assetId in previousValues) 1 else 0)

        val sorted = available.shuffled(random).sortedBy(::priority)
        return targets.zip(sorted).associate { (slot, assetId) -> slot.id to assetId }
    }
}
