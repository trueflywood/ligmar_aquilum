package com.trueflywood.ligmaraquilum.ligmar.advice

import com.trueflywood.ligmaraquilum.ligmar.model.ParsedItem

/**
 * Маршрутизация: флакон → [FlaskAdvisor], иначе → [GearAdvisor].
 */
class AdviceService(
    private val gearAdvisor: GearAdvisor = GearAdvisor(),
    private val flaskAdvisor: FlaskAdvisor = FlaskAdvisor(),
) {
    fun evaluate(trigger: AdviceTrigger, context: AdviceContext): List<Advice> =
        evaluateOutcome(trigger, context).advice

    fun evaluateOutcome(trigger: AdviceTrigger, context: AdviceContext): AdviceOutcome {
        if (trigger is AdviceTrigger.NewItem && FlaskAdvisor.isFlask(trigger.item)) {
            return AdviceOutcome(flaskAdvisor.evaluate(trigger, context))
        }
        return gearAdvisor.evaluateOutcome(trigger, context)
    }

    fun evaluateNewItem(item: ParsedItem, context: AdviceContext): List<Advice> =
        evaluate(AdviceTrigger.NewItem(item), context)

    fun evaluateNewItemOutcome(item: ParsedItem, context: AdviceContext): AdviceOutcome =
        evaluateOutcome(AdviceTrigger.NewItem(item), context)
}
