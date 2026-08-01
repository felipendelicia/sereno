package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Los tres tipos de java.time se guardan como numeros, no como texto ISO: el archivo queda
 * chico, la comparacion es exacta y no depende del Locale del dispositivo.
 * Van con serializador propio registrado en cada propiedad con `@Serializable(with = ...)`,
 * no con `@file:UseSerializers`, para que en Modelos.kt se vea el formato de cada campo.
 */

/** epoch millis. Se pierde la precision de nanos de Instant; el proyecto nunca la usa. */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.sereno.Instant", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeLong(value.toEpochMilli())
    }

    override fun deserialize(decoder: Decoder): Instant =
        Instant.ofEpochMilli(decoder.decodeLong())
}

/** Segundo del dia, 0..86399. Los horarios del usuario nunca tienen fraccion de segundo. */
object LocalTimeSerializer : KSerializer<LocalTime> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.sereno.LocalTime", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: LocalTime) {
        encoder.encodeInt(value.toSecondOfDay())
    }

    override fun deserialize(decoder: Decoder): LocalTime =
        LocalTime.ofSecondOfDay(decoder.decodeInt().toLong())
}

/** 1 = lunes .. 7 = domingo, que es exactamente DayOfWeek.getValue(). */
object DayOfWeekSerializer : KSerializer<DayOfWeek> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.sereno.DayOfWeek", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: DayOfWeek) {
        encoder.encodeInt(value.value)
    }

    override fun deserialize(decoder: Decoder): DayOfWeek =
        DayOfWeek.of(decoder.decodeInt())
}
