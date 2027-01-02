package tv.miqat.companion.core

class LgInstallSlot(id: String) {
    companion object {
        const val expiredExit = 75
    }

    init {
        val uuid = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        require(uuid.matches(id))
    }

    private val folder = "/media/developer/temp"
    val packagePath = "$folder/miqat-$id.ipk"
    private val ticket = "$packagePath.claim-"
    private val clock = "now=\$(date +%s) || exit 1; "

    private val checkClaims = "for d in $folder/miqat-*.ipk.claim-*; do " +
        "[ \"\$d\" != \"\$mine\" ] && [ -d \"\$d\" ] || continue; " +
        "start=\${d##*-}; case \$start in ''|*[!0-9]*) continue;; esac; " +
        "if [ \"\$start\" -gt \$((now-300)) ]; then printf busy; exit 0; fi; " +
        "rmdir \"\$d\" || [ ! -d \"\$d\" ] || exit 1; done; printf ready"

    val prepare = "mkdir -p $folder || exit 1; " + clock + "mine=; " + checkClaims

    // Publish before enumerating so two contenders cannot both observe themselves alone.
    val reserve = clock + "mine=$ticket\$now; mkdir \"\$mine\" || exit 1; " + checkClaims

    // Leave time for the three-minute install command even if the SSH session is lost.
    val begin = clock + "set -- $ticket*; start=\${1##*-}; " +
        "[ -d \"\$1\" ] && [ \"\$start\" -le \"\$now\" ] && [ \"\$start\" -gt \$((now-60)) ] || exit $expiredExit; exec "

    val releaseCommand = "for d in $ticket*; do if [ -d \"\$d\" ]; then rmdir \"\$d\" || exit 1; fi; done"
}
