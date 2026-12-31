package fi.nikosavola.immichwear.datalayer

import android.content.Context

/**
 * Null, because these builds don't come from Google Play. Its phone app is signed with another key,
 * and could not reach them.
 */
@Suppress("UnusedParameter", "FunctionOnlyReturningConstant")
fun phoneAppOpener(context: Context): (suspend () -> Boolean)? = null
