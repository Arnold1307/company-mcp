package de.papplic.ccr.governance;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the current frontmatter behaviour of {@link ReleaseService}: broken YAML is still ignored
 * (the strict-or-tolerant decision is open), but it must no longer be dropped without a trace.
 */
class ReleaseServiceFrontmatterTest {

    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        logger = (Logger) LoggerFactory.getLogger(ReleaseService.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    @Test
    void wellFormedFrontmatterIsParsedWithoutWarning() {
        Map<String, Object> meta = ReleaseService.parseFrontmatter("---\nname: demo\nversion: 1.0.0\n---\n# Body");

        assertThat(meta).containsEntry("name", "demo").containsEntry("version", "1.0.0");
        assertThat(warnings()).isEmpty();
    }

    @Test
    void brokenYamlIsIgnoredAndLogsAWarning() {
        Map<String, Object> meta = ReleaseService.parseFrontmatter("---\nname: [unclosed\n---\n# Body");

        assertThat(meta).isEmpty();
        assertThat(warnings()).singleElement()
                .satisfies(e -> assertThat(e.getFormattedMessage()).contains("not valid YAML"));
    }

    @Test
    void frontmatterThatIsNotAMappingLogsAWarning() {
        Map<String, Object> meta = ReleaseService.parseFrontmatter("---\njust a string\n---\n# Body");

        assertThat(meta).isEmpty();
        assertThat(warnings()).singleElement()
                .satisfies(e -> assertThat(e.getFormattedMessage()).contains("not a YAML mapping"));
    }

    @Test
    void contentWithoutFrontmatterIsSilentBecauseItIsNotAnError() {
        assertThat(ReleaseService.parseFrontmatter("# Just markdown")).isEmpty();
        assertThat(warnings()).isEmpty();
    }

    private List<ILoggingEvent> warnings() {
        return appender.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
    }
}
