package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.Serializable

/** Lo que el Traductor extrae de una StatusBarNotification. Sin tipos de Android. */
@Serializable
data class RawNotif(
    val paquete: String,
    val shortcutId: String?,
    val categoria: String?,
    val canalId: String?,
    val esResumenDeGrupo: Boolean,
    /** `android.isGroupConversation`; null = el extra no estaba presente. */
    val esConversacionDeGrupo: Boolean?,
    val tieneMessagingStyle: Boolean,
    /** Person.name del ultimo Message entrante de la MessagingStyle. */
    val remitente: String?,
    val textoUltimoMensaje: String?,
    /** `android.selfDisplayName`. */
    val nombrePropio: String?,
    /** Hay algun URI content://com.android.contacts/... en `android.people`. */
    val agendado: Boolean,
    /** extras `last_row_id`; -1 si falta. */
    val lastRowId: Long,
    /** `notification.when` en epoch millis. */
    val cuandoMs: Long,
)

/** Notificacion que el Clasificador acepto como mensaje 1-a-1 de WhatsApp. */
data class MensajeWa(
    val jid: String,
    val nombreVisible: String,
    val texto: String?,
    val agendado: Boolean,
    val lastRowId: Long,
    val cuandoMs: Long,
)

@Serializable
data class Contacto(
    val jid: String,
    val nombreVisible: String,
    val agendado: Boolean = false,
    val urgente: Boolean = false,
    @Serializable(with = InstantSerializer::class) val vistoPorUltimaVez: Instant,
    val ultimoRowId: Long = -1L,
)

@Serializable
data class Horario(
    val dias: Set<@Serializable(with = DayOfWeekSerializer::class) DayOfWeek>,
    @Serializable(with = LocalTimeSerializer::class) val desde: LocalTime,
    @Serializable(with = LocalTimeSerializer::class) val hasta: LocalTime,
)

@Serializable
data class Config(
    val armadoManual: Boolean = false,
    val horario: Horario? = null,
    val forzarAltavoz: Boolean = true,
    /** != null ES el sentinela de restauracion pendiente (spec §8). */
    val volumenAlarmaPrevio: Int? = null,
    /** AudioDeviceInfo.type de la salida activa cuando se guardo el volumen. */
    val salidaAudioPrevia: Int? = null,
    val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"),
    val pendientesPorNombre: Set<String> = emptySet(),
)

@Serializable
data class Entrada(
    @Serializable(with = InstantSerializer::class) val cuando: Instant,
    val remitente: String,
    /** "DISPARO" | "IGNORADO" */
    val veredicto: String,
    val motivo: String,
)

sealed interface Veredicto {
    data object Disparar : Veredicto
    data class Ignorar(val motivo: Motivo) : Veredicto
}

/** `texto` es exactamente lo que ve el usuario en el bloque Registro. */
enum class Motivo(val texto: String) {
    NO_ARMADO("no armado"),
    FUERA_DE_HORARIO("fuera de horario"),
    REMITENTE_DESCONOCIDO("remitente nuevo"),
    REMITENTE_NO_URGENTE("no marcado como urgente"),
    ALARMA_SONANDO("la alarma ya estaba sonando"),
    NO_ES_MENSAJE_NUEVO("repost, no es mensaje nuevo"),
    MENSAJE_VIEJO("mensaje viejo (sincronizacion)"),
}

/** Lo que TriggerPolicy necesita del mundo mutable, ya resuelto por el llamador. */
data class EstadoObservado(
    val alarmaSonando: Boolean,
    val contacto: Contacto?,
)

/** Raiz unica del DataStore. Un solo archivo, un solo Serializer. */
@Serializable
data class EstadoPersistido(
    val config: Config = Config(),
    /** jid -> Contacto */
    val contactos: Map<String, Contacto> = emptyMap(),
    /** Mas reciente primero. Tope TOPE_REGISTRO. */
    val registro: List<Entrada> = emptyList(),
    /** epoch millis del ultimo signo de vida del listener; 0 = nunca. */
    val heartbeatMs: Long = 0L,
    val onboardingCompletado: Boolean = false,
    val tileOfrecido: Boolean = false,
)

object Constantes {
    /** spec §7.2: mensaje viejo. */
    const val VENTANA_MENSAJE_VIEJO_MS = 120_000L
    /** spec §8.8: corte de seguridad de la alarma. */
    const val CORTE_SEGURIDAD_MS = 120_000L
    /** spec §6: tope del registro circular. */
    const val TOPE_REGISTRO = 20
    /** spec §10: aviso de contacto urgente que no aparece. */
    const val DIAS_SIN_VER_AVISO = 3L
    /** spec §10: el heartbeat se considera muerto pasado esto. */
    const val HEARTBEAT_MUERTO_MS = 30 * 60_000L
    /** spec §10: periodo del watchdog. */
    const val PERIODO_WATCHDOG_MS = 15 * 60_000L
    /** spec §10: unico reintento tras onListenerDisconnected. */
    const val REINTENTO_BINDING_MS = 10_000L
    const val SUFIJO_INDIVIDUAL = "@s.whatsapp.net"
    const val SUFIJO_LID = "@lid"
}
