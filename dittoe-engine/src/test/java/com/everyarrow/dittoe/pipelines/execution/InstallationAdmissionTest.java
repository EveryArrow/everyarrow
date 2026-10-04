package com.everyarrow.dittoe.pipelines.execution;

import com.everyarrow.installation.AuthorizationException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InstallationAdmissionTest {
    @Test void applicationDeniesBeforeReadingMetadataOrOpeningResources() {
        var application = new PipelineRunApplication(scope -> {
            assertEquals("dittoe", scope);
            throw new AuthorizationException("INSTALLATION_UNREGISTERED");
        });
        assertEquals("INSTALLATION_UNREGISTERED", assertThrows(AuthorizationException.class,
                () -> application.run(new String[]{"--pipeline-name", "must-not-open"})).reason());
    }
}
