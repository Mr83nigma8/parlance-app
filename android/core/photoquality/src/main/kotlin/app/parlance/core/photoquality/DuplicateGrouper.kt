package app.parlance.core.photoquality

/**
 * Lightweight descriptor used to cluster near-duplicates and pick the sharpest frame.
 * [index] is a zero-based caller index; never carries file paths or personal data.
 */
data class PhotoFingerprint(
    val index: Int,
    val dHash: Long,
    val sharpness: Double,
    val tieBreakerScore: Int = 0,
) {
    init {
        require(index >= 0) { "Photo index must be non-negative." }
        require(sharpness.isFinite() && sharpness >= 0.0) { "Sharpness must be finite and non-negative." }
    }
}

/**
 * A cluster of two or more visually near-duplicate photos and the index of the sharpest one.
 */
data class DuplicateGroup(
    val memberIndices: List<Int>,
    val sharpestIndex: Int,
) {
    init {
        require(memberIndices.size >= 2) { "A duplicate group must contain at least two photos." }
        require(sharpestIndex in memberIndices) { "sharpestIndex must belong to memberIndices." }
    }

    /** Members of the group other than [sharpestIndex], in ascending index order. */
    val redundantIndices: List<Int>
        get() = memberIndices.filter { it != sharpestIndex }
}

/**
 * Groups near-duplicate photos whose 64-bit dHashes are within [maxHammingDistance] bits
 * (connected components via union-find) and selects the sharpest photo in each group.
 */
object DuplicateGrouper {
    const val DEFAULT_MAX_HAMMING_DISTANCE = 10

    fun group(
        photos: List<PhotoFingerprint>,
        maxHammingDistance: Int = DEFAULT_MAX_HAMMING_DISTANCE,
    ): List<DuplicateGroup> {
        require(maxHammingDistance in 0..64) { "maxHammingDistance must be in 0..64." }
        if (photos.size < 2) return emptyList()

        val seenIndices = HashSet<Int>(photos.size)
        for (photo in photos) {
            require(seenIndices.add(photo.index)) { "Duplicate photo index: ${photo.index}." }
        }

        val n = photos.size
        val parent = IntArray(n) { it }
        val rank = IntArray(n)

        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) {
                root = parent[root]
            }
            var cur = x
            while (cur != root) {
                val next = parent[cur]
                parent[cur] = root
                cur = next
            }
            return root
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra == rb) return
            when {
                rank[ra] < rank[rb] -> parent[ra] = rb
                rank[ra] > rank[rb] -> parent[rb] = ra
                else -> {
                    parent[rb] = ra
                    rank[ra]++
                }
            }
        }

        for (i in 0 until n) {
            val hashI = photos[i].dHash
            for (j in (i + 1) until n) {
                if (DifferenceHash.hammingDistance(hashI, photos[j].dHash) <= maxHammingDistance) {
                    union(i, j)
                }
            }
        }

        val clusters = LinkedHashMap<Int, MutableList<PhotoFingerprint>>()
        for (i in 0 until n) {
            clusters.getOrPut(find(i)) { mutableListOf() }.add(photos[i])
        }

        return clusters.values
            .asSequence()
            .filter { it.size >= 2 }
            .map { members ->
                val sortedMembers = members.sortedBy { it.index }
                val sharpest = sortedMembers.reduce { best, candidate ->
                    when {
                        candidate.sharpness > best.sharpness -> candidate
                        candidate.sharpness < best.sharpness -> best
                        candidate.tieBreakerScore > best.tieBreakerScore -> candidate
                        candidate.tieBreakerScore < best.tieBreakerScore -> best
                        candidate.index < best.index -> candidate
                        else -> best
                    }
                }
                DuplicateGroup(
                    memberIndices = sortedMembers.map { it.index },
                    sharpestIndex = sharpest.index,
                )
            }
            .sortedBy { it.memberIndices.first() }
            .toList()
    }
}
