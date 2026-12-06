package local.collage.workspace.pairingassist

import kotlinx.coroutines.ensureActive
import local.collage.workspace.assetlibrary.PhotoAsset
import local.collage.workspace.colorassist.ColorAssistEngine
import local.collage.workspace.colorassist.SoftBackgroundMath
import local.collage.workspace.composition.PhotoSlot
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

data class SmartPairSuggestion(
    val assignments: Map<String, String>,
    val reason: String,
)

/**
 * Lightweight on-device smart pairing engine.
 * Excludes staged photos, samples up to 36 candidates, evaluates hue harmony, luminance balance,
 * and orientation complementarity with zero heavy ML binary bloat.
 */
class SmartPairingEngine(
    private val colorAssist: ColorAssistEngine,
) {
    suspend fun propose(
        slots: List<PhotoSlot>,
        keepingSlotId: String?,
        candidates: List<PhotoAsset>,
        stagedUsage: Map<String, Int>,
        previousPair: Set<String> = emptySet(),
    ): SmartPairSuggestion? {
        if (slots.size < 2) return null
        val targetSlots = slots.filter { it.id != keepingSlotId }
        if (targetSlots.isEmpty()) return null

        val keptAssetId = slots.firstOrNull { it.id == keepingSlotId }?.assetId
        val keptAsset = keptAssetId?.let { id -> candidates.firstOrNull { it.id == id } }

        // Exclude already-staged photos (matching macOS spec)
        val unusedPool = candidates.filter { asset ->
            asset.id != keptAssetId && (stagedUsage[asset.id] ?: 0) == 0
        }
        if (unusedPool.size < targetSlots.size) return null

        val sampled = unusedPool.shuffled(Random.Default).take(MAX_SAMPLE_CANDIDATES)
        val profiles = LinkedHashMap<String, SoftBackgroundMath.PhotoProfile>()

        if (keptAsset != null) {
            colorAssist.profileOf(keptAsset.id)?.let { profiles[keptAsset.id] = it }
        }
        for (asset in sampled) {
            coroutineContext.ensureActive()
            colorAssist.profileOf(asset.id)?.let { profiles[asset.id] = it }
        }

        val analyzed = sampled.filter { profiles.containsKey(it.id) }
        if (analyzed.size < targetSlots.size) return null

        // Anchor photo: either the pinned photo or a strong candidate from the sampled pool
        val anchor = keptAsset?.takeIf { profiles.containsKey(it.id) } ?: analyzed.first()
        val anchorProfile = profiles[anchor.id] ?: return null

        if (targetSlots.size == 1 && keptAsset != null) {
            val scored = analyzed.map { candidate ->
                val p = profiles[candidate.id]!!
                val (score, reason) = scorePair(anchor, anchorProfile, candidate, p, previousPair)
                Triple(candidate, score, reason)
            }.sortedByDescending { it.second }

            val topChoices = scored.take(min(5, scored.size))
            val picked = topChoices.random()
            return SmartPairSuggestion(
                assignments = mapOf(targetSlots.first().id to picked.first.id),
                reason = picked.third,
            )
        }

        // Unpinned multi-slot: evaluate best pairs among sampled candidates
        val pairCandidates = ArrayList<Triple<Pair<PhotoAsset, PhotoAsset>, Double, String>>()
        val limit = min(analyzed.size, 24)
        for (i in 0 until limit) {
            for (j in i + 1 until limit) {
                val a = analyzed[i]
                val b = analyzed[j]
                val pa = profiles[a.id] ?: continue
                val pb = profiles[b.id] ?: continue
                val (score, reason) = scorePair(a, pa, b, pb, previousPair)
                pairCandidates.add(Triple(a to b, score, reason))
            }
        }
        if (pairCandidates.isEmpty()) return null
        val topPairs = pairCandidates.sortedByDescending { it.second }.take(5)
        val chosen = topPairs.random()
        val chosenList = mutableListOf(chosen.first.first, chosen.first.second)

        // If page has 3+ slots, append additional harmonious unused photos
        if (targetSlots.size > 2) {
            val used = chosenList.mapTo(HashSet()) { it.id }
            val extras = analyzed.filter { it.id !in used }.take(targetSlots.size - 2)
            chosenList.addAll(extras)
        }

        if (chosenList.size < targetSlots.size) return null
        val assignments = targetSlots.zip(chosenList).associate { (slot, asset) -> slot.id to asset.id }
        return SmartPairSuggestion(assignments = assignments, reason = chosen.third)
    }

    private fun scorePair(
        a: PhotoAsset,
        pa: SoftBackgroundMath.PhotoProfile,
        b: PhotoAsset,
        pb: SoftBackgroundMath.PhotoProfile,
        previousPair: Set<String>,
    ): Pair<Double, String> {
        var score = 0.0
        val reasons = ArrayList<String>(2)

        val ha = pa.dominantHue
        val hb = pb.dominantHue
        if (ha != null && hb != null) {
            val rawDiff = abs(ha - hb)
            val hueDist = min(rawDiff, 1.0 - rawDiff) * 360.0
            when {
                hueDist <= 38.0 -> {
                    score += 3.2 - (hueDist / 38.0) * 0.6
                    reasons.add("同色系呼应")
                }
                hueDist in 145.0..180.0 -> {
                    score += 2.7
                    reasons.add("冷暖互补")
                }
                hueDist in 55.0..115.0 -> {
                    score += 1.6
                    reasons.add("层次对比")
                }
                else -> score += 0.8
            }
        } else if (ha == null && hb == null) {
            score += 2.4
            reasons.add("黑白极简呼应")
        } else {
            score += 1.2
        }

        val lumDiff = abs(pa.meanValue - pb.meanValue)
        if (lumDiff in 0.12..0.42) {
            score += 1.4
            reasons.add("明暗节奏平衡")
        } else if (lumDiff < 0.12) {
            score += 1.0
            reasons.add("影调统一")
        }

        // Same orientation stacks especially cleanly in 3:4 / 1:1 two-up layouts
        val aLandscape = a.size.width >= a.size.height
        val bLandscape = b.size.width >= b.size.height
        if (aLandscape == bLandscape) {
            score += 0.9
        }

        // Slight penalty if repeating exact previous pair
        if (a.id in previousPair && b.id in previousPair) {
            score -= 2.5
        }

        val summary = if (reasons.isEmpty()) "色调与影调搭配" else reasons.take(2).joinToString(" · ")
        return score to summary
    }

    companion object {
        private const val MAX_SAMPLE_CANDIDATES = 36
    }
}
