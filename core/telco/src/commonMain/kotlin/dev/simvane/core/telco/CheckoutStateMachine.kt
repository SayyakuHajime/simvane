package dev.simvane.core.telco

import dev.simvane.core.scoring.ScoredOffer
import dev.simvane.core.scoring.StackingRule

sealed interface CheckoutUiState {
    data class Review(
        val scoredOffer: ScoredOffer,
        val targetSim: SimAccount,
        val paymentMethod: PaymentMethod = PaymentMethod.QRIS,
        val overwriteAcknowledged: Boolean = false,
    ) : CheckoutUiState {
        val canPayWithPulsa: Boolean
            get() = scoredOffer.offer.priceIdr > 0L && targetSim.pulsaIdr >= scoredOffer.offer.priceIdr
        val requiresFrictionGate: Boolean
            get() = scoredOffer.requiresOverwriteWarning ||
                (scoredOffer.offer.stackingRule == StackingRule.UNKNOWN && targetSim.buckets.mainGb > 0.0) ||
                targetSim.isEsimOff
        val canProceed: Boolean get() = !requiresFrictionGate || overwriteAcknowledged
    }

    data class PulsaFinalConfirm(
        val scoredOffer: ScoredOffer,
        val targetSim: SimAccount,
    ) : CheckoutUiState

    data class CreatingOrder(
        val scoredOffer: ScoredOffer,
        val targetSim: SimAccount,
        val paymentMethod: PaymentMethod,
        val clientRequestId: String,
    ) : CheckoutUiState

    data class QrAwaitingPayment(
        val scoredOffer: ScoredOffer,
        val order: CheckoutOrder,
    ) : CheckoutUiState

    data class VerifyingCarrier(
        val scoredOffer: ScoredOffer,
        val order: CheckoutOrder,
    ) : CheckoutUiState

    data class Activated(
        val scoredOffer: ScoredOffer,
        val order: CheckoutOrder,
    ) : CheckoutUiState

    data class FailedOrExpired(
        val scoredOffer: ScoredOffer,
        val order: CheckoutOrder?,
        val reason: String,
        val isTimeoutNoAutoRetry: Boolean = false,
    ) : CheckoutUiState
}

sealed interface CheckoutEvent {
    data class SelectPaymentMethod(val method: PaymentMethod) : CheckoutEvent
    data class SetOverwriteAcknowledged(val acknowledged: Boolean) : CheckoutEvent
    data object ProceedFromReview : CheckoutEvent
    data object BackToReview : CheckoutEvent
    data class ConfirmPulsaSubmit(val clientRequestId: String) : CheckoutEvent
    data class OrderCreated(val order: CheckoutOrder) : CheckoutEvent
    data object StartVerification : CheckoutEvent
    data object ManualStatusCheck : CheckoutEvent
    data class StatusUpdated(val status: OrderStatus, val message: String? = null) : CheckoutEvent
    data class NetworkTimeout(val message: String) : CheckoutEvent
}

object CheckoutStateMachine {

    fun initial(scoredOffer: ScoredOffer, targetSim: SimAccount): CheckoutUiState.Review =
        CheckoutUiState.Review(
            scoredOffer = scoredOffer,
            targetSim = targetSim,
            paymentMethod = PaymentMethod.QRIS,
            overwriteAcknowledged = false,
        )

    fun reduce(state: CheckoutUiState, event: CheckoutEvent): CheckoutUiState = when (state) {
        is CheckoutUiState.Review -> reduceReview(state, event)
        is CheckoutUiState.PulsaFinalConfirm -> reducePulsaConfirm(state, event)
        is CheckoutUiState.CreatingOrder -> reduceCreatingOrder(state, event)
        is CheckoutUiState.QrAwaitingPayment -> reduceQrAwaiting(state, event)
        is CheckoutUiState.VerifyingCarrier -> reduceVerifying(state, event)
        is CheckoutUiState.Activated -> state
        is CheckoutUiState.FailedOrExpired -> reduceFailedOrExpired(state, event)
    }

    private fun isOrderMatching(
        order: CheckoutOrder,
        scoredOffer: ScoredOffer,
        targetSim: SimAccount,
        expectedMethod: PaymentMethod,
    ): Boolean = order.paymentMethod == expectedMethod &&
        order.offerId == scoredOffer.offer.id &&
        order.operator == targetSim.operator &&
        (order.amountIdr <= 0L || order.amountIdr == scoredOffer.offer.priceIdr)

    private fun reduceReview(
        state: CheckoutUiState.Review,
        event: CheckoutEvent,
    ): CheckoutUiState = when (event) {
        is CheckoutEvent.SelectPaymentMethod -> {
            if (event.method == PaymentMethod.PULSA && !state.canPayWithPulsa) {
                state
            } else {
                state.copy(paymentMethod = event.method)
            }
        }

        is CheckoutEvent.SetOverwriteAcknowledged -> {
            state.copy(overwriteAcknowledged = event.acknowledged)
        }

        CheckoutEvent.ProceedFromReview -> {
            if (!state.canProceed) {
                state
            } else if (state.paymentMethod == PaymentMethod.PULSA) {
                if (!state.canPayWithPulsa) {
                    state
                } else {
                    CheckoutUiState.PulsaFinalConfirm(
                        scoredOffer = state.scoredOffer,
                        targetSim = state.targetSim,
                    )
                }
            } else {
                CheckoutUiState.CreatingOrder(
                    scoredOffer = state.scoredOffer,
                    targetSim = state.targetSim,
                    paymentMethod = PaymentMethod.QRIS,
                    clientRequestId = "req_${state.scoredOffer.offer.id}",
                )
            }
        }

        is CheckoutEvent.OrderCreated -> {
            if (!state.canProceed || state.paymentMethod != PaymentMethod.QRIS) {
                state
            } else if (
                isOrderMatching(
                    order = event.order,
                    scoredOffer = state.scoredOffer,
                    targetSim = state.targetSim,
                    expectedMethod = PaymentMethod.QRIS,
                )
            ) {
                CheckoutUiState.QrAwaitingPayment(
                    scoredOffer = state.scoredOffer,
                    order = event.order,
                )
            } else {
                // PULSA orders must pass through PulsaFinalConfirm first, and mismatched orders are ignored.
                state
            }
        }

        is CheckoutEvent.NetworkTimeout -> CheckoutUiState.FailedOrExpired(
            scoredOffer = state.scoredOffer,
            order = null,
            reason = event.message,
            isTimeoutNoAutoRetry = true,
        )

        CheckoutEvent.BackToReview,
        is CheckoutEvent.ConfirmPulsaSubmit,
        CheckoutEvent.StartVerification,
        CheckoutEvent.ManualStatusCheck,
        is CheckoutEvent.StatusUpdated -> state
    }

    private fun reducePulsaConfirm(
        state: CheckoutUiState.PulsaFinalConfirm,
        event: CheckoutEvent,
    ): CheckoutUiState = when (event) {
        CheckoutEvent.BackToReview -> CheckoutUiState.Review(
            scoredOffer = state.scoredOffer,
            targetSim = state.targetSim,
            paymentMethod = PaymentMethod.PULSA,
            overwriteAcknowledged = true,
        )

        is CheckoutEvent.ConfirmPulsaSubmit -> CheckoutUiState.CreatingOrder(
            scoredOffer = state.scoredOffer,
            targetSim = state.targetSim,
            paymentMethod = PaymentMethod.PULSA,
            clientRequestId = event.clientRequestId,
        )

        CheckoutEvent.ProceedFromReview -> state

        is CheckoutEvent.OrderCreated -> {
            if (
                !isOrderMatching(
                    order = event.order,
                    scoredOffer = state.scoredOffer,
                    targetSim = state.targetSim,
                    expectedMethod = PaymentMethod.PULSA,
                )
            ) {
                state
            } else if (event.order.status == OrderStatus.ACTIVATED) {
                CheckoutUiState.Activated(
                    scoredOffer = state.scoredOffer,
                    order = event.order,
                )
            } else {
                CheckoutUiState.VerifyingCarrier(
                    scoredOffer = state.scoredOffer,
                    order = event.order.copy(status = OrderStatus.VERIFYING_CARRIER),
                )
            }
        }

        is CheckoutEvent.NetworkTimeout -> CheckoutUiState.FailedOrExpired(
            scoredOffer = state.scoredOffer,
            order = null,
            reason = event.message,
            isTimeoutNoAutoRetry = true,
        )

        is CheckoutEvent.SelectPaymentMethod,
        is CheckoutEvent.SetOverwriteAcknowledged,
        CheckoutEvent.StartVerification,
        CheckoutEvent.ManualStatusCheck,
        is CheckoutEvent.StatusUpdated -> state
    }

    private fun reduceCreatingOrder(
        state: CheckoutUiState.CreatingOrder,
        event: CheckoutEvent,
    ): CheckoutUiState = when (event) {
        is CheckoutEvent.OrderCreated -> {
            if (
                !isOrderMatching(
                    order = event.order,
                    scoredOffer = state.scoredOffer,
                    targetSim = state.targetSim,
                    expectedMethod = state.paymentMethod,
                )
            ) {
                state
            } else when (state.paymentMethod) {
                PaymentMethod.QRIS -> CheckoutUiState.QrAwaitingPayment(
                    scoredOffer = state.scoredOffer,
                    order = event.order,
                )

                PaymentMethod.PULSA -> if (event.order.status == OrderStatus.ACTIVATED) {
                    CheckoutUiState.Activated(
                        scoredOffer = state.scoredOffer,
                        order = event.order,
                    )
                } else {
                    CheckoutUiState.VerifyingCarrier(
                        scoredOffer = state.scoredOffer,
                        order = event.order.copy(status = OrderStatus.VERIFYING_CARRIER),
                    )
                }
            }
        }

        is CheckoutEvent.NetworkTimeout -> CheckoutUiState.FailedOrExpired(
            scoredOffer = state.scoredOffer,
            order = null,
            reason = event.message,
            isTimeoutNoAutoRetry = true,
        )

        // Ignore duplicate ProceedFromReview / ConfirmPulsaSubmit and all other events while creating.
        CheckoutEvent.ProceedFromReview,
        is CheckoutEvent.ConfirmPulsaSubmit,
        is CheckoutEvent.SelectPaymentMethod,
        is CheckoutEvent.SetOverwriteAcknowledged,
        CheckoutEvent.BackToReview,
        CheckoutEvent.StartVerification,
        CheckoutEvent.ManualStatusCheck,
        is CheckoutEvent.StatusUpdated -> state
    }

    private fun reduceQrAwaiting(
        state: CheckoutUiState.QrAwaitingPayment,
        event: CheckoutEvent,
    ): CheckoutUiState = when (event) {
        CheckoutEvent.StartVerification -> CheckoutUiState.VerifyingCarrier(
            scoredOffer = state.scoredOffer,
            order = state.order.copy(status = OrderStatus.VERIFYING_CARRIER),
        )

        is CheckoutEvent.StatusUpdated -> applyStatusUpdate(
            scoredOffer = state.scoredOffer,
            order = state.order,
            status = event.status,
            message = event.message,
            fallback = state,
        )

        is CheckoutEvent.NetworkTimeout -> CheckoutUiState.FailedOrExpired(
            scoredOffer = state.scoredOffer,
            order = state.order.copy(status = OrderStatus.TIMEOUT_CHECK_MANUALLY),
            reason = event.message,
            isTimeoutNoAutoRetry = true,
        )

        is CheckoutEvent.SelectPaymentMethod,
        is CheckoutEvent.SetOverwriteAcknowledged,
        CheckoutEvent.ProceedFromReview,
        CheckoutEvent.BackToReview,
        is CheckoutEvent.ConfirmPulsaSubmit,
        is CheckoutEvent.OrderCreated,
        CheckoutEvent.ManualStatusCheck -> state
    }

    private fun reduceVerifying(
        state: CheckoutUiState.VerifyingCarrier,
        event: CheckoutEvent,
    ): CheckoutUiState = when (event) {
        is CheckoutEvent.StatusUpdated -> applyStatusUpdate(
            scoredOffer = state.scoredOffer,
            order = state.order,
            status = event.status,
            message = event.message,
            fallback = state,
        )

        is CheckoutEvent.NetworkTimeout -> CheckoutUiState.FailedOrExpired(
            scoredOffer = state.scoredOffer,
            order = state.order.copy(status = OrderStatus.TIMEOUT_CHECK_MANUALLY),
            reason = event.message,
            isTimeoutNoAutoRetry = true,
        )

        is CheckoutEvent.SelectPaymentMethod,
        is CheckoutEvent.SetOverwriteAcknowledged,
        CheckoutEvent.ProceedFromReview,
        CheckoutEvent.BackToReview,
        is CheckoutEvent.ConfirmPulsaSubmit,
        is CheckoutEvent.OrderCreated,
        CheckoutEvent.StartVerification,
        CheckoutEvent.ManualStatusCheck -> state
    }

    private fun reduceFailedOrExpired(
        state: CheckoutUiState.FailedOrExpired,
        event: CheckoutEvent,
    ): CheckoutUiState = when (event) {
        CheckoutEvent.ManualStatusCheck -> {
            if (state.isTimeoutNoAutoRetry && state.order != null) {
                CheckoutUiState.VerifyingCarrier(
                    scoredOffer = state.scoredOffer,
                    order = state.order.copy(status = OrderStatus.VERIFYING_CARRIER),
                )
            } else {
                state
            }
        }

        is CheckoutEvent.SelectPaymentMethod,
        is CheckoutEvent.SetOverwriteAcknowledged,
        CheckoutEvent.ProceedFromReview,
        CheckoutEvent.BackToReview,
        is CheckoutEvent.ConfirmPulsaSubmit,
        is CheckoutEvent.OrderCreated,
        CheckoutEvent.StartVerification,
        is CheckoutEvent.StatusUpdated,
        is CheckoutEvent.NetworkTimeout -> state
    }

    private fun applyStatusUpdate(
        scoredOffer: ScoredOffer,
        order: CheckoutOrder,
        status: OrderStatus,
        message: String?,
        fallback: CheckoutUiState,
    ): CheckoutUiState = when (status) {
        OrderStatus.ACTIVATED -> CheckoutUiState.Activated(
            scoredOffer = scoredOffer,
            order = order.copy(status = OrderStatus.ACTIVATED),
        )

        OrderStatus.VERIFYING_CARRIER -> CheckoutUiState.VerifyingCarrier(
            scoredOffer = scoredOffer,
            order = order.copy(status = OrderStatus.VERIFYING_CARRIER),
        )

        OrderStatus.EXPIRED,
        OrderStatus.CANCELLED -> CheckoutUiState.FailedOrExpired(
            scoredOffer = scoredOffer,
            order = order.copy(status = status),
            reason = message ?: "Order ${status.name.lowercase()}",
            isTimeoutNoAutoRetry = false,
        )

        OrderStatus.TIMEOUT_CHECK_MANUALLY -> CheckoutUiState.FailedOrExpired(
            scoredOffer = scoredOffer,
            order = order.copy(status = OrderStatus.TIMEOUT_CHECK_MANUALLY),
            reason = message ?: "Carrier status timed out — check SIM balance before retrying.",
            isTimeoutNoAutoRetry = true,
        )

        OrderStatus.AWAITING_PAYMENT -> fallback
    }
}
