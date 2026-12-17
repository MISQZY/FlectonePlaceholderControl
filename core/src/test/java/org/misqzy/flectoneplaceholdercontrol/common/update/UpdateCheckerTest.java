package org.misqzy.flectoneplaceholdercontrol.common.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UpdateCheckerTest {

    @Test
    void highestTagIgnoresNonSemverAndPreReleasesAndFindsHighestRelease() {
        String json = """
                [
                  {"name": "nightly"},
                  {"name": "v0.3.0-beta.1"},
                  {"name": "v0.1.9"},
                  {"name": "V0.2.0"},
                  {"name": "0.1.10"}
                ]
                """;
        assertEquals("0.2.0", UpdateChecker.highestTag(json));
        assertNull(UpdateChecker.highestTag(""));
        assertNull(UpdateChecker.highestTag("[]"));
    }
}
