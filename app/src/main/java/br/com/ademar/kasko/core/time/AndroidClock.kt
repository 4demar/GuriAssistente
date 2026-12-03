package br.com.ademar.kasko.core.time

import android.os.SystemClock
import br.com.ademar.kasko.domain.repository.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** [Clock] de produção: relógio de parede, `elapsedRealtime` monotônico e fuso atual do dispositivo. */
@Singleton
class AndroidClock @Inject constructor() : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()

    override fun monotonicMillis(): Long = SystemClock.elapsedRealtime()

    /** Lido a cada chamada para acompanhar mudanças de fuso feitas pelo usuário. */
    override fun zone(): ZoneId = ZoneId.systemDefault()
}
