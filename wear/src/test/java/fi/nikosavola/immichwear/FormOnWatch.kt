package fi.nikosavola.immichwear

import org.junit.Assume.assumeTrue

/** Skips a test that types the address and key on the watch, in a flavor that can't do that. */
internal fun assumeFormOnWatch() =
  assumeTrue("This flavor only signs in from the phone", BuildConfig.SUPPORTS_DIRECT_WATCH_LOGIN)
