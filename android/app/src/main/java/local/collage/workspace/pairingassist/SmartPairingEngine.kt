package local.collage.workspace.pairingassist

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
 * Excludes staged photos, compares every profiled photo in the folder (analysing at most 120 new ones
 * per tap), evaluates hue harmony, luminance balance,
 * orientation complementarity and near-duplicates with zero heavy ML binary bloat.
 *
 * Anchor rules mirror macOS `SmartPairingPool`: a pinned photo anchors the page; otherwise a lone
 * photo already on the page anchors it (it gets partners instead of being replaced).
 */
class SmartPairingEngine(
    private val colorAssist: ColorAssistEngine,
) {
    /**
     * Profiles the folder in the background (colour profile + near-duplicate signature) so the
     * first smart pairing tap only compares cached results. Cancel freely: finished photos stay cached.
     */
    suspend fun prewarm(photos: List<PhotoAsset>) {
        val todo = photos.asSequence().filter { !colorAssist.hasProfile(it.id) }.take(PREWARM_LIMIT).toList()
        if (todo.isEmpty()) return
        val gate = Semaphore(PREWARM_CONCURRENCY)
        coroutineScope {
            for (asset in todo) {
                launch { gate.withPermit { colorAssist.profileOf(asset.id) } }
            }
        }
    }

    suspend fun propose(
        slots: List<PhotoSlot>,
        keepingSlotId: String?,
        candidates: List<PhotoAsset>,
        stagedUsage: Map<String, Int>,
        previousPair: Set<String> = emptySet(),
    ): SmartPairSuggestion? {
        val plan = SmartPairingRules.plan(slots, keepingSlotId, candidates, stagedUsage) ?: return null
        // Compare every photo already profiled; analyse at most FRESH_ANALYSIS_LIMIT new ones per tap.
        val considered = SmartPairingRules.considered(plan.pool, colorAssist::hasProfile, Random.Default)
        val loaded = coroutineScope {
            (listOfNotNull(plan.anchor) + considered).map { asset ->
                async { asset.id to colorAssist.profileOf(asset.id) }
            }.awaitAll()
        }
        coroutineContext.ensureActive()
        val profiles = LinkedHashMap<String, SoftBackgroundMath.PhotoProfile>()
        for ((id, profile) in loaded) if (profile != null) profiles[id] = profile
        val signatures = profiles.keys.associateWith { colorAssist.signatureOf(it) }
        return SmartPairingRules.choose(plan, considered, profiles, signatures, previousPair, Random.Default)
    }

}

private const val PREWARM_LIMIT = 512
private const val PREWARM_CONCURRENCY = 2

/** Pure selection rules (no I/O), shared by [SmartPairingEngine] and the JVM tests. */
internal object SmartPairingRules {
    private const val TOP_CHOICES = 5

    /** New (unprofiled) photos analysed per tap; profiled ones are always compared. */
    const val FRESH_ANALYSIS_LIMIT = 120

    /** Random seed photos for an unpinned page; each is ranked against every other candidate. */
    private const val PAIR_SEEDS = 8

    /** Every profiled photo plus a random batch of unprofiled ones (no fixed-size sample). */
    fun considered(pool: List<PhotoAsset>, isProfiled: (String) -> Boolean, random: Random): List<PhotoAsset> {
        val (profiled, fresh) = pool.partition { isProfiled(it.id) }
        return profiled + fresh.shuffled(random).take(FRESH_ANALYSIS_LIMIT)
    }

    /** Larger than the whole positive score range, so a burst twin only wins when nothing else exists. */
    const val DUPLICATE_PENALTY = 10.0

    /** Random variety only among comparable results (mirrors macOS `PhotoPairing.closeMatches`). */
    private const val CLOSE_SCORE_MARGIN = 1.0

    private inline fun <T> closeChoices(sortedDescending: List<T>, score: (T) -> Double): List<T> {
        val best = score(sortedDescending.first())
        return sortedDescending.take(TOP_CHOICES).takeWhile { score(it) >= best - CLOSE_SCORE_MARGIN }
    }

    class Plan(
        val anchor: PhotoAsset?,
        val targetSlots: List<PhotoSlot>,
        val pool: List<PhotoAsset>,
    )

    fun plan(
        slots: List<PhotoSlot>,
        keepingSlotId: String?,
        candidates: List<PhotoAsset>,
        stagedUsage: Map<String, Int>,
    ): Plan? {
        if (slots.size < 2) return null
        val unused = { id: String -> (stagedUsage[id] ?: 0) == 0 }
        val pinnedSlot = slots.firstOrNull { it.id == keepingSlotId && it.assetId != null }
        val loneSlot = if (pinnedSlot == null) {
            slots.singleOrNull { it.assetId != null }?.takeIf { slot -> slot.assetId?.let(unused) == true }
        } else {
            null
        }
        val anchorSlot = pinnedSlot ?: loneSlot
        val anchorId = anchorSlot?.assetId
        val anchor = anchorId?.let { id -> candidates.firstOrNull { it.id == id } }
        val targetSlots = slots.filter { it.id != anchorSlot?.id }
        val pool = candidates.filter { it.id != anchorId && unused(it.id) }
        if (targetSlots.isEmpty() || pool.size < targetSlots.size) return null
        return Plan(anchor, targetSlots, pool)
    }

    fun choose(
        plan: Plan,
        sampled: List<PhotoAsset>,
        profiles: Map<String, SoftBackgroundMath.PhotoProfile>,
        signatures: Map<String, NearDuplicate.Signature?>,
        previousPair: Set<String>,
        random: Random,
    ): SmartPairSuggestion? {
        val analyzed = sampled.filter { profiles.containsKey(it.id) }
        val needed = plan.targetSlots.size
        if (analyzed.size < needed) return null

        fun score(a: PhotoAsset, b: PhotoAsset): Pair<Double, String> {
            val (base, reason) = scorePair(a, profiles.getValue(a.id), b, profiles.getValue(b.id), previousPair)
            val duplicate = NearDuplicate.isNearDuplicate(signatures[a.id], signatures[b.id])
            return (if (duplicate) base - DUPLICATE_PENALTY else base) to reason
        }

        val anchor = plan.anchor?.takeIf { profiles.containsKey(it.id) }
        val chosen = ArrayList<PhotoAsset>(needed + 1)
        val reason: String
        if (anchor != null) {
            val ranked = analyzed.map { it to score(anchor, it) }.sortedByDescending { it.second.first }
            val picked = closeChoices(ranked) { it.second.first }.random(random)
            chosen += anchor
            chosen += picked.first
            reason = picked.second.second
        } else {
            val pairs = ArrayList<Triple<PhotoAsset, PhotoAsset, Pair<Double, String>>>()
            for (seed in analyzed.shuffled(random).take(PAIR_SEEDS)) {
                for (other in analyzed) if (other !== seed) pairs += Triple(seed, other, score(seed, other))
            }
            if (pairs.isEmpty()) return null
            val picked = closeChoices(pairs.sortedByDescending { it.third.first }) { it.third.first }.random(random)
            chosen += picked.first
            chosen += picked.second
            reason = picked.third.second
        }

        // Extra slots (3+): greedily add the photo that harmonises best with everything already chosen.
        val partnersNeeded = needed + (if (anchor != null) 1 else 0)
        while (chosen.size < partnersNeeded) {
            val next = analyzed.filter { it !in chosen }
                .maxByOrNull { candidate -> chosen.sumOf { score(it, candidate).first } / chosen.size }
                ?: return null
            chosen += next
        }

        val partners = if (anchor != null) chosen.drop(1) else chosen
        val assignments = plan.targetSlots.zip(partners).associate { (slot, asset) -> slot.id to asset.id }
        return SmartPairSuggestion(assignments = assignments, reason = reason)
    }

    fun scorePair(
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
}
