package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Oracle for {@link ReleaseActionContext}: a plain, null-checked carrier. */
class ReleaseActionContextTest {

    // Pins ENGINE-RELEASE-3.
    @Test
    void carriesEveryFieldVerbatim(@TempDir Path tempDir) {
        Path resourcesDir = tempDir.resolve("src/main/resources");

        ReleaseActionContext context = new ReleaseActionContext(tempDir, resourcesDir, "1.2.3");

        assertThat(context.projectBaseDir()).isEqualTo(tempDir);
        assertThat(context.resourcesDir()).isEqualTo(resourcesDir);
        assertThat(context.projectVersion()).isEqualTo("1.2.3");
    }

    @Test
    // Intentional null arguments: this test verifies the fail-fast guards reject them.
    // Pins ENGINE-RELEASE-3.
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullFields(@TempDir Path tempDir) {
        assertThatThrownBy(() -> new ReleaseActionContext(null, tempDir, "1.0.0"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("projectBaseDir");
        assertThatThrownBy(() -> new ReleaseActionContext(tempDir, null, "1.0.0"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("resourcesDir");
        assertThatThrownBy(() -> new ReleaseActionContext(tempDir, tempDir, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("projectVersion");
    }
}
