package tv.miqat.companion.core

class LgInstallSlot(id: String, owner: String) {
    init {
        val uuid = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        require(uuid.matches(id) && uuid.matches(owner))
    }

    private val folder = "/media/developer/temp"
    val packagePath = "$folder/miqat-$id.ipk"
    private val ticket = "$packagePath.claim-$owner-"
    private val clock = "now=\$(date +%s) || exit 1; "

    // Publish before enumerating so two contenders cannot both observe themselves alone.
    // After a lost SSH session, allow one minute to start and three minutes for the install command.
    val reserve = clock + "mine=$ticket\$now; mkdir \"\$mine\" || exit 1; " +
        "for d in $folder/miqat-*.ipk.claim-*; do " +
        "[ \"\$d\" != \"\$mine\" ] && [ -d \"\$d\" ] || continue; " +
        "start=\${d##*-}; case \$start in ''|*[!0-9]*) continue;; esac; " +
        "case \$d in *.ipk.claim-$owner-*) ;; " +
        "*) if [ \"\$start\" -gt \$((now-300)) ]; then printf busy; exit 0; fi;; esac; " +
        "rmdir \"\$d\" || [ ! -d \"\$d\" ] || exit 1; done; printf ready"

    val begin = clock + "set -- $ticket*; start=\${1##*-}; " +
        "[ -d \"\$1\" ] && [ \"\$start\" -le \"\$now\" ] && [ \"\$start\" -gt \$((now-60)) ] || exit 1; exec "

    val release = "for d in $ticket*; do if [ -d \"\$d\" ]; then rmdir \"\$d\" || exit 1; fi; done"
}
