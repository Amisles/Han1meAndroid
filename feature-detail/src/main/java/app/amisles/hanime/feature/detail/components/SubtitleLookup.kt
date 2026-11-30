package app.amisles.hanime.feature.detail.components

import app.amisles.hanime.domain.model.SubtitleCue

/**
 * 取当前时间点应显示的字幕。
 *
 * 按 startMs 二分找到最后一条已开始的句子，再确认还没越过它的 endMs：字幕条数上千，
 * 播放时每 100ms 查一次，线性扫描会让主线程白白抖一下。
 */
internal fun List<SubtitleCue>.cueAt(positionMs: Long): SubtitleCue? {
    if (isEmpty()) return null
    var low = 0
    var high = size - 1
    var candidate = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (this[mid].startMs <= positionMs) {
            candidate = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    if (candidate < 0) return null
    val cue = this[candidate]
    return if (positionMs < cue.endMs) cue else null
}
