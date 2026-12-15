// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import uniffi.approval_exchange.AdmissionAction
import uniffi.approval_exchange.AdmissionRole
import uniffi.approval_exchange.AdmissionView
import uniffi.approval_exchange.Exchange

internal sealed interface AdmissionCommand : Operation {
    data class Start(val role: AdmissionRole) : AdmissionCommand

    data object Resume : AdmissionCommand

    data object Cancel : AdmissionCommand

    data object Export : AdmissionCommand

    data class Submit(val action: AdmissionAction) : AdmissionCommand
}

internal fun Operation.opensSession(state: ScreenState): Boolean =
    this == Action.START ||
        this is QuorumTrial ||
        this is AdmissionCommand.Start ||
        this == AdmissionCommand.Resume ||
        (this == AdmissionCommand.Cancel && state.stage == Stage.START)

internal class AdmissionSession(
    private val core: Exchange,
    private val files: PrivateTransfer,
    private val phase: (Int) -> Unit = {},
    private val publish: (ByteArray, () -> Unit) -> Unit,
) {
    fun run(command: AdmissionCommand, previous: ScreenState): ScreenState {
        val view =
            when (command) {
                is AdmissionCommand.Start -> core.admissionStart(command.role)
                AdmissionCommand.Resume -> return screen(core.admissionResume())
                AdmissionCommand.Cancel -> {
                    files.discardOutgoing()
                    core.admissionCancel()
                    return ScreenState(message = R.string.admission_cancelled)
                }
                AdmissionCommand.Export -> {
                    val current = checkNotNull(previous.admission)
                    check(current.hasPacket)
                    export()
                    return screen(current).copy(message = R.string.admission_exported)
                }
                is AdmissionCommand.Submit -> {
                    check(command.action in checkNotNull(previous.admission).actions)
                    val input =
                        when (command.action) {
                            AdmissionAction.READ_CARD,
                            AdmissionAction.READ_SETUP,
                            AdmissionAction.RECEIVE,
                            AdmissionAction.RETRY ->
                                files.receive() ?: return previous.copy(message = R.string.no_input)
                            else -> byteArrayOf()
                        }
                    files.discardOutgoing()
                    phase(R.string.check_vault)
                    core.admissionSubmit(command.action, input)
                }
            }
        if (view.hasPacket) export()
        return screen(view)
    }

    private fun export() {
        files.discardOutgoing()
        phase(R.string.prepare_packet)
        val packet = core.admissionPacket()
        publish(packet) {
            phase(R.string.check_export)
            core.admissionHandoff(packet)
        }
    }

    private fun screen(view: AdmissionView): ScreenState =
        ScreenState(stage = Stage.ADMISSION, admission = view)
}
