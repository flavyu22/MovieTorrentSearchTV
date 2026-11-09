package io.github.flavyu22.movietorrentsearchtv.security

import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The TorrServer release feed is a single exact allow-listed URL. Anything else — other
 * hosts, other paths, queries, credentials, cleartext — must be rejected so the notice can
 * never be steered toward an attacker-controlled endpoint.
 */
class TorrserverReleaseUrlPolicyTest {

    @Test
    fun acceptsOnlyTheCanonicalFeedUrl() {
        assertEquals(
            "https://api.github.com/repos/YouROK/TorrServer/releases/latest",
            TorrserverReleaseUrlPolicy.validate(RemoteHosts.TORRSERVER_RELEASES_API_URL),
        )
        // Explicit 443 is equivalent to the default port.
        assertEquals(
            "https://api.github.com/repos/YouROK/TorrServer/releases/latest",
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com:443/repos/YouROK/TorrServer/releases/latest",
            ),
        )
    }

    @Test
    fun rejectsEverythingElse() {
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "http://api.github.com/repos/YouROK/TorrServer/releases/latest",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com/repos/YouROK/TorrServer/releases",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com/repos/evil/TorrServer/releases/latest",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com.evil.com/repos/YouROK/TorrServer/releases/latest",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://user:pass@api.github.com/repos/YouROK/TorrServer/releases/latest",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com/repos/YouROK/TorrServer/releases/latest?x=1",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com/repos/YouROK/TorrServer/releases/latest#frag",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com:8443/repos/YouROK/TorrServer/releases/latest",
            ),
        )
        assertNull(
            TorrserverReleaseUrlPolicy.validate(
                "https://api.github.com/repos/YouROK/TorrServer/releases/../releases/latest",
            ),
        )
        assertNull(TorrserverReleaseUrlPolicy.validate(""))
        assertNull(TorrserverReleaseUrlPolicy.validate("not a url"))
    }
}