package dev.piyush.paisa.ui

import dev.piyush.paisa.data.Account
import dev.piyush.paisa.data.BankCommand
import dev.piyush.paisa.data.TYPE_BANK
import dev.piyush.paisa.data.TYPE_CARD
import dev.piyush.paisa.data.TYPE_FASTAG

/**
 * What an account is from the user's point of view, and the edit being made to
 * one before it is written.
 *
 * There is no Compose in this file on purpose. Translating a shape back into the
 * two database fields is where a wrong answer moves somebody's money to the
 * wrong account, so it is plain Kotlin that a unit test can reach.
 */

/**
 * The database stores this as two fields: a debit card is a bank account that has
 * a parent, which is what makes the balance engine fold its spending into the
 * account the money really leaves. Users do not think in two fields, so the UI
 * offers one choice of four and translates.
 */
enum class Shape { BANK, CREDIT, DEBIT, WALLET }

fun shapeOf(a: Account): Shape = when {
    a.type == TYPE_CARD -> Shape.CREDIT
    a.type == TYPE_FASTAG -> Shape.WALLET
    a.linkedTo != null -> Shape.DEBIT
    else -> Shape.BANK
}

fun shapeLabel(s: Shape): String = when (s) {
    Shape.BANK -> "Bank account"
    Shape.CREDIT -> "Credit card"
    Shape.DEBIT -> "Debit card"
    Shape.WALLET -> "Wallet"
}

/** A limit in whole rupees reads better without the trailing ".0". */
internal fun limitText(v: Double?): String = when {
    v == null -> ""
    v == kotlin.math.floor(v) -> v.toLong().toString()
    else -> v.toString()
}

/**
 * One account as it is being edited, before anything is written.
 *
 * Setup used to change the database as you typed and tapped. Holding the edit
 * here instead means the row on screen and the row in the database only meet
 * when Save is pressed, so an abandoned edit leaves nothing behind.
 */
internal data class AccountDraft(
    val name: String,
    val shape: Shape,
    val limit: String,
    val parent: String?,
    val hidden: Boolean
) {
    val type: String
        get() = when (shape) {
            Shape.CREDIT -> TYPE_CARD
            Shape.WALLET -> TYPE_FASTAG
            else -> TYPE_BANK
        }

    /** Only a debit card keeps a parent. Every other shape stands on its own. */
    val linkedTo: String? get() = if (shape == Shape.DEBIT) parent else null

    /** Only a credit card keeps a limit, and the user may type it with commas. */
    val creditLimit: Double?
        get() = if (shape == Shape.CREDIT)
            limit.replace(",", "").trim().toDoubleOrNull() else null

    /** What still stops this being saved, or null when it is ready. */
    fun problem(hasParents: Boolean): String? = when {
        name.isBlank() -> "Give the account a name."
        shape == Shape.DEBIT && !hasParents ->
            "Add the bank account first. A debit card has to spend from one."
        shape == Shape.DEBIT && parent == null ->
            "Choose the account this card spends from."
        shape == Shape.CREDIT && limit.isNotBlank() && creditLimit == null ->
            "The credit limit has to be a number."
        else -> null
    }

    companion object {
        fun of(a: Account) = AccountDraft(
            name = a.name,
            shape = shapeOf(a),
            limit = limitText(a.creditLimit),
            parent = a.linkedTo,
            hidden = a.hidden
        )
    }
}

/** One bank's balance enquiry code, while it is being changed. */
internal data class CommandDraft(val body: String, val to: String, val call: String) {
    val problem: String?
        get() = when {
            body.isBlank() -> "The message to send cannot be empty."
            to.isBlank() -> "The number to send it to cannot be empty."
            call.isBlank() -> "The missed call number cannot be empty."
            else -> null
        }

    companion object {
        fun of(c: BankCommand) = CommandDraft(c.smsBody, c.smsTo, c.callNumber)
    }
}
