package com.example.playback

import com.example.domain.model.RepeatMode
import kotlin.random.Random

/**
 * Non-repeating shuffle bag with a back-navigation history stack so Shuffle never repeats
 * the same tracks before exhausting the queue and Previous returns to the actual prior track.
 */
internal class ShuffleBagQueue(
    private val random: Random = Random.Default
) {
    private val remainingIndices = ArrayDeque<Int>()
    private val backHistory = ArrayDeque<Int>()
    private var trackedQueueSize: Int = 0

    fun reset(queueSize: Int, currentIndex: Int) {
        trackedQueueSize = queueSize
        remainingIndices.clear()
        backHistory.clear()
        refillRemaining(queueSize, excludeIndex = currentIndex)
    }

    fun onQueueModified(newQueueSize: Int, newCurrentIndex: Int) {
        if (newQueueSize <= 0) {
            trackedQueueSize = 0
            remainingIndices.clear()
            backHistory.clear()
            return
        }
        trackedQueueSize = newQueueSize
        backHistory.retainAll { it in 0 until newQueueSize && it != newCurrentIndex }
        val validRemaining = remainingIndices
            .filter { it in 0 until newQueueSize && it != newCurrentIndex }
            .distinct()
        remainingIndices.clear()
        if (validRemaining.isNotEmpty()) {
            remainingIndices.addAll(validRemaining)
        } else {
            refillRemaining(newQueueSize, excludeIndex = newCurrentIndex)
        }
    }

    fun onManualJump(fromIndex: Int, toIndex: Int, queueSize: Int) {
        if (queueSize <= 0) return
        if (fromIndex in 0 until queueSize && fromIndex != toIndex) {
            pushHistory(fromIndex)
        }
        remainingIndices.remove(toIndex)
        if (trackedQueueSize != queueSize) {
            onQueueModified(queueSize, toIndex)
        }
    }

    fun nextIndex(queueSize: Int, currentIndex: Int, repeatMode: RepeatMode): Int? {
        if (queueSize <= 1) {
            return if (queueSize == 1 && repeatMode == RepeatMode.ALL) 0 else null
        }
        if (trackedQueueSize != queueSize) {
            onQueueModified(queueSize, currentIndex)
        }
        remainingIndices.remove(currentIndex)

        if (remainingIndices.isEmpty()) {
            if (repeatMode == RepeatMode.ALL) {
                refillRemaining(queueSize, excludeIndex = currentIndex)
            } else {
                return null
            }
        }
        val next = remainingIndices.removeFirstOrNull() ?: return null
        if (currentIndex in 0 until queueSize) {
            pushHistory(currentIndex)
        }
        return next
    }

    fun previousIndex(queueSize: Int, currentIndex: Int, repeatMode: RepeatMode): Int? {
        if (queueSize <= 0) return null
        while (backHistory.isNotEmpty()) {
            val prev = backHistory.removeLast()
            if (prev in 0 until queueSize && prev != currentIndex) {
                if (currentIndex in 0 until queueSize) {
                    remainingIndices.addFirst(currentIndex)
                }
                return prev
            }
        }
        return when {
            currentIndex - 1 >= 0 -> currentIndex - 1
            repeatMode == RepeatMode.ALL -> queueSize - 1
            else -> 0
        }
    }

    private fun refillRemaining(queueSize: Int, excludeIndex: Int) {
        if (queueSize <= 1) return
        val pool = (0 until queueSize).filter { it != excludeIndex }.shuffled(random)
        remainingIndices.addAll(pool)
    }

    private fun pushHistory(index: Int) {
        if (backHistory.lastOrNull() == index) return
        backHistory.addLast(index)
        while (backHistory.size > MAX_HISTORY) {
            backHistory.removeFirst()
        }
    }

    private companion object {
        const val MAX_HISTORY = 100
    }
}
