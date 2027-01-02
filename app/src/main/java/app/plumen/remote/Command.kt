/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

/** Remote commands with their MQTT service path (spec section 5). */
enum class Command(val service: String) {
    CLIMATE_ON("/ThermalPrecond"),
    CLIMATE_OFF("/ThermalPrecond"),
    CHARGE_START("/VehCharge"),
    CHARGE_STOP("/VehCharge"),
    WAKE("/VehCharge/state"),
    /** Stores new preconditioning programs; the current climate state is sent unchanged. */
    PROGRAMS("/ThermalPrecond"),
    HORN("/Horn"),
    LIGHTS("/Lights"),
    LOCK("/Doors"),
    UNLOCK("/Doors"),
}

/** Why remote control cannot be used right now (spec section 6). */
enum class RemoteBlock { NONE, NOT_CONNECTED, NOT_SET_UP, REJECTED }

/**
 * Outcome of a command. [code] is the vehicle's return code when one arrived. [error] is one of
 * "rejected", "limit", "no_answer", "not_ready", "no_vehicle", "refused", "vehicle_error",
 * "unknown_vehicle", "network", "failed", [Answers.NOT_INCLUDED] or [UNDERWAY]. [detail] is the technical reason of a connection problem, such as
 * "MQTT connect: code 5"; it never holds a token, code or customer number.
 */
data class CommandResult(
    val ok: Boolean, val code: String? = null, val error: String? = null, val detail: String? = null,
    /** What happened on the way, oldest first. */
    val steps: List<StepAt> = emptyList(),
    /** What Stellantis gave as the reason for [code], see [Answers.plainReason]. */
    val reason: String? = null,
    /** Refused, and the car's services include no remote control, see [app.plumen.domain.CarRights.withoutRemote]. */
    val noServices: Boolean = false,
) {
    /** Stellantis took it, but the outcome is not known: the car may still carry it out. */
    val underway: Boolean get() = error == UNDERWAY

    /** The car does not have this function, or its connected services do not include it. */
    val notSupported: Boolean get() = !ok && (code == "300" || error == Answers.NOT_INCLUDED)

    companion object { const val UNDERWAY = "underway" }
}
