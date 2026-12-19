package tv.miqat.companion.core

class LgGuidePassphrase {
    private var pairing: String? = null
    private var hostKey: String? = null
    private var phrase = ""

    fun forConnection(pairing: String?, hostKey: String?, entered: String, saved: String?): String {
        if (pairing != this.pairing || hostKey != this.hostKey) clear()
        return entered.ifEmpty { phrase.ifEmpty { saved.orEmpty() } }
    }

    fun connected(pairing: String?, hostKey: String?, phrase: String, remember: Boolean) {
        clear()
        if (!remember && !pairing.isNullOrEmpty() && !hostKey.isNullOrEmpty() && phrase.isNotEmpty()) {
            this.pairing = pairing
            this.hostKey = hostKey
            this.phrase = phrase
        }
    }

    fun clear() {
        pairing = null
        hostKey = null
        phrase = ""
    }
}
