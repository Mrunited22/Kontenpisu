package com.mrunited.kontenpisu.model

import java.util.UUID

enum class ServiceCategory(val label: String) {
    AI("AI"),
    SOCIAL("Sosial & Mail")
}

data class ServiceDef(
    val id: String,
    val name: String,
    val url: String,
    val category: ServiceCategory,
    val badgeColorHex: Long,
    val isCustom: Boolean = false
)

data class CookieEntry(
    val url: String,
    val domain: String,
    val name: String,
    val value: String,
    val path: String = "/"
)

data class AccountSlot(
    val id: String = UUID.randomUUID().toString(),
    val serviceId: String,
    val label: String,
    val isFavorite: Boolean = false,
    // Field lama keluarga Pisu (pin tab Musepisu). KontenPisu tidak
    // memakainya: tab melayang otomatis berisi 5 akun tim yang sedang
    // dibuka. Field tetap dibaca/ditulis supaya backup lama dan
    // backup aplikasi saudara tetap bisa diimport tanpa rusak.
    val isTabPinned: Boolean = false,
    val cookies: List<CookieEntry> = emptyList(),
    val visitedOrigins: List<String> = emptyList()
)

data class AppState(
    val services: List<ServiceDef>,
    val accounts: List<AccountSlot>,
    val activeAccountId: String? = null,
    // Field lama pin tab; diabaikan KontenPisu (tab otomatis per
    // tim), dipertahankan hanya untuk kompatibilitas backup.
    val tabPinsSet: Boolean = false,
    // v1.4.2 Mode Hemat Baterai: hanya akun yang dipakai yang hidup.
    val batterySaver: Boolean = false,
    // v1.4.8 Mode Gelap kulit aplikasi. Default pastel terang.
    // darkModeSet membedakan backup lama (belum ada field tema,
    // tema HP sekarang dipertahankan) dari pilihan eksplisit user.
    val darkMode: Boolean = false,
    val darkModeSet: Boolean = false,
    // v1.4.9 Musepisu55: saklar Kunci Luar Negeri + Papan Komando.
    // Field aditif: backup lama tanpa field ini default OFF dan
    // aplikasi lama mengabaikannya. lockSwitchSet membedakan
    // pilihan eksplisit dari backup lama.
    val lockSwitchOn: Boolean = false,
    val lockSwitchSet: Boolean = false,
    val commandRoles: Map<String, String> = emptyMap(),
    val commandMainSlotId: String? = null,
    val commandSelectedIds: List<String> = emptyList()
)

object DefaultCatalog {
    val defaultServices = listOf(
        ServiceDef("museai", "Muse", "https://muse.ai", ServiceCategory.AI, 0xFF2563EB),
        ServiceDef("facebook", "Facebook", "https://m.facebook.com", ServiceCategory.SOCIAL, 0xFF1877F2),
        ServiceDef("instagram", "Instagram", "https://www.instagram.com", ServiceCategory.SOCIAL, 0xFFE1306C),
        ServiceDef("tiktok", "TikTok", "https://www.tiktok.com", ServiceCategory.SOCIAL, 0xFF111827),
        ServiceDef("threads", "Threads", "https://www.threads.net", ServiceCategory.SOCIAL, 0xFF374151)
    )

    /** Awal tetap 5 tim; user bisa menambah satu per ketuk sampai 10. */
    const val INITIAL_TEAMS = 5
    const val MAX_TEAMS = 10

    fun slotId(team: Int, serviceId: String) = "konten_tim${team}_$serviceId"

    /** Nomor tim dari ID slot KontenPisu, null bila bukan pola tim. */
    fun teamOfSlot(slotId: String): Int? =
        Regex("^konten_tim(\\d+)_").find(slotId)?.groupValues?.get(1)?.toIntOrNull()

    fun teamAccounts(team: Int): List<AccountSlot> =
        defaultServices.map { svc ->
            AccountSlot(
                id = slotId(team, svc.id),
                serviceId = svc.id,
                label = "Tim $team ${svc.name}",
                visitedOrigins = listOf(svc.url)
            )
        }

    /** Pastikan slot 5 layanan ada untuk tim 1..teamCount (dibatasi
     *  5..10) tanpa menyentuh akun/login yang sudah ada. Dipakai saat
     *  menambah tim dan saat import backup berisi tim 6-10. */
    fun ensureTeamSlots(state: AppState, teamCount: Int): AppState {
        val count = teamCount.coerceIn(INITIAL_TEAMS, MAX_TEAMS)
        val missing = (1..count).flatMap { teamAccounts(it) }
            .filter { def -> state.accounts.none { it.id == def.id } }
        if (missing.isEmpty()) return state
        return state.copy(accounts = state.accounts + missing)
    }

    /** Jumlah tim yang sudah ada slotnya di state (minimal 5). */
    fun teamCountOf(state: AppState): Int =
        (state.accounts.mapNotNull { teamOfSlot(it.id) }.maxOrNull() ?: INITIAL_TEAMS)
            .coerceIn(INITIAL_TEAMS, MAX_TEAMS)

    fun createInitialState(): AppState {
        val accounts = (1..INITIAL_TEAMS).flatMap { teamAccounts(it) }
        return AppState(services = defaultServices, accounts = accounts, activeAccountId = null)
    }
}
