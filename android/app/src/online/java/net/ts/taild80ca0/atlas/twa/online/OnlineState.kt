package net.ts.taild80ca0.atlas.twa.online

import net.ts.taild80ca0.atlas.twa.sync.ServerSnapshot

/** Why the list could not be read, with the words the person sees (Portuguese, no codes). */
enum class OnlineProblem(val message: String) {
    /** No connectivity, DNS or timeout. */
    OFFLINE("Sem conexão com o servidor. Confira a internet e tente de novo."),

    /** 5xx, 429 or a refused TLS handshake. */
    SERVER("O servidor não está disponível agora. Tente de novo em instantes."),

    /** The credential is gone or was refused: the house must be connected again. */
    NO_ACCESS("Sem acesso à casa. Reconecte pelo menu ⋯."),

    /** A 4xx or a body that is not a snapshot this client accepts. */
    UNEXPECTED("O servidor respondeu algo inesperado. Tente de novo."),
}

/**
 * What the widgets and the quick panel show. The server is the source of truth: [Ready] holds the last snapshot
 * it sent, verbatim, and nothing else is kept or queued.
 */
sealed interface OnlineState {
    /** Nothing was read yet, or the first read is being retried. */
    data object Loading : OnlineState

    /**
     * The list is on screen. [problem] is set when the latest reload failed: the snapshot shown is then the last
     * one the server gave, and the screen says it may be out of date.
     */
    data class Ready(val snapshot: ServerSnapshot, val problem: OnlineProblem? = null) : OnlineState

    /** The first read failed; there is no list to show. */
    data class Failed(val problem: OnlineProblem) : OnlineState
}

/**
 * The label of the category the snapshot holds for [itemPublicId]: what the add feedback says ("Leite adicionado
 * em Laticínios"). [fallback] is for an item or a category the
 * snapshot no longer shows.
 */
fun ServerSnapshot.categoryLabel(itemPublicId: String, fallback: String = "Sem categoria"): String {
    val item = listItems.firstOrNull { it.publicId == itemPublicId }
    return categories.firstOrNull { it.publicId == item?.categoryPublicId }?.name ?: fallback
}
