package com.sereno.alarm

/**
 * Bandera de proceso: "la alarma esta sonando ahora mismo".
 *
 * La lee el listener (Tarea 9) para armar `EstadoObservado.alarmaSonando` de TriggerPolicy.
 * No va en el DataStore porque los callbacks del listener son @UiThread (spec §13) y no pueden
 * suspender para leer disco; ademas es estado de proceso puro: si el proceso muere, no hay
 * alarma sonando.
 *
 * @Volatile porque la escribe la corrutina de AlarmController y la lee el hilo del binder.
 */
object EstadoAlarma {
    @Volatile
    var sonando: Boolean = false
}
