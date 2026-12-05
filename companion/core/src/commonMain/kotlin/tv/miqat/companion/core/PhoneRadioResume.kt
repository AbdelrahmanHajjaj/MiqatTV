package tv.miqat.companion.core

class PhoneRadioResume {
    var pending = false
        private set

    fun interrupt(engaged: Boolean, adhan: Boolean, enabled: Boolean) {
        pending = adhan && enabled && (engaged || pending)
    }

    fun cancel() {
        pending = false
    }

    fun finish(enabled: Boolean, sameStation: Boolean): Boolean {
        val resume = pending && enabled && sameStation
        cancel()
        return resume
    }

    companion object {
        const val defaultEnabled = false
    }
}
