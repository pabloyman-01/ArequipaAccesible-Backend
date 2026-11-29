package pe.arequipa.accesible.infrastructure.whatsapp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.PlatformTransactionManager;
import pe.arequipa.accesible.application.usecase.ReportesUseCase;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort;
import pe.arequipa.accesible.domain.port.out.UsuarioRepositoryPort;
import pe.arequipa.accesible.domain.port.out.WhatsAppCodigoPort;
import pe.arequipa.accesible.infrastructure.config.WhatsAppConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WhatsAppProviderConfigTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(WhatsAppConfig.class)
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(UsuarioRepositoryPort.class, () -> mock(UsuarioRepositoryPort.class))
            .withBean(ReporteRepositoryPort.class, () -> mock(ReporteRepositoryPort.class))
            .withBean(WhatsAppCodigoPort.class, () -> mock(WhatsAppCodigoPort.class))
            .withBean(ReportesUseCase.class, () -> mock(ReportesUseCase.class))
            .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
            .withPropertyValues("app.whatsapp.habilitado=true", "app.reportes.habilitado=true",
                    "app.whatsapp.frontend-url=https://app.example.test");

    @Test void wasenderStartsWithoutMetaCredentials() {
        context.withPropertyValues("app.whatsapp.proveedor=wasender",
                "app.whatsapp.wasender.api-key=session-key-for-tests").run(result -> {
            assertThat(result).hasSingleBean(WasenderWhatsAppClient.class)
                    .hasSingleBean(WhatsAppUseCase.class).doesNotHaveBean(MetaWhatsAppClient.class);
        });
    }

    @Test void metaRemainsTheDefaultProvider() {
        context.withPropertyValues("app.whatsapp.phone-number-id=12345", "app.whatsapp.graph-version=v27.0",
                "app.whatsapp.access-token=meta-token-for-tests").run(result -> {
            assertThat(result).hasSingleBean(MetaWhatsAppClient.class)
                    .hasSingleBean(WhatsAppUseCase.class).doesNotHaveBean(WasenderWhatsAppClient.class);
        });
    }
}
