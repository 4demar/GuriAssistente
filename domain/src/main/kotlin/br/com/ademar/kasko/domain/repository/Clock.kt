package br.com.ademar.kasko.domain.repository

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Relógio injetável para testes com tempo controlado (CloudDeadline, timestamps, data/hora). */
interface Clock {
    /** Epoch em milissegundos (timestamps de mensagens, 10.1). */
    fun nowMillis(): Long

    /** Tempo monotônico em milissegundos, para medir prazos (6.3). */
    fun monotonicMillis(): Long

    /** Fuso do dispositivo. */
    fun zone(): ZoneId

    fun localDateTime(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis()), zone())
}
