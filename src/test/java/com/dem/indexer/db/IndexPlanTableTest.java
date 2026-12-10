package com.dem.indexer.db;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.tables.records.IndexPlanRecord;
import java.time.OffsetDateTime;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IndexPlanTableTest {

    @Autowired
    private DSLContext dsl;

    @BeforeEach
    void clearIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
    }

    @Test
    void rowWithOnlyDomainIsInserted() {
        // GIVEN an empty index plan
        // WHEN a row with only the domain is inserted
        IndexPlanRecord inserted = dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "example.com")
                .returning()
                .fetchSingle();

        // THEN it gets an id and creation time, and the discovery columns stay empty
        assertThat(inserted.getId()).isNotNull();
        assertThat(inserted.getCreatedAt()).isNotNull();
        assertThat(inserted.getCanonicalUrl()).isNull();
        assertThat(inserted.getRobotsTxtUrl()).isNull();
        assertThat(inserted.getLastDiscoveryAt()).isNull();
        assertThat(inserted.getDiscoveryStatus()).isNull();
        assertThat(inserted.getDiscoveryError()).isNull();
        assertThat(inserted.getNextDiscoveryAt()).isNull();
        assertThat(inserted.getDiscoveryFailures()).isZero();
    }

    @Test
    void duplicateDomainIsRejected() {
        // GIVEN a plan that already contains the domain
        insertDomain("example.com");

        // WHEN the same domain is inserted again
        // THEN the unique constraint rejects it
        assertThatThrownBy(() -> insertDomain("example.com"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_domain_key");
    }

    @Test
    void duplicateDomainIsSkippedOnConflictDoNothing() {
        // GIVEN a plan that already contains the domain
        insertDomain("example.com");

        // WHEN the same domain is loaded with on conflict do nothing
        int insertedRows = dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "example.com")
                .onConflictDoNothing()
                .execute();

        // THEN nothing is inserted and the plan still holds one row
        assertThat(insertedRows).isZero();
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(1);
    }

    @Test
    void unknownDiscoveryStatusIsRejected() {
        // GIVEN a discovery attempt with a status other than success or failed
        // WHEN it is inserted
        // THEN the status check constraint rejects it
        assertThatThrownBy(() -> insertDiscovery("unknown", OffsetDateTime.now()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_discovery_status_check");
    }

    @Test
    void successAndFailedDiscoveryStatusesAreAccepted() {
        // GIVEN discovery attempts with each allowed status
        // WHEN they are inserted
        insertDiscovery("success", OffsetDateTime.now());
        insertDiscovery("failed", OffsetDateTime.now());

        // THEN both rows are stored
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(2);
    }

    @Test
    void discoveryStatusWithoutAttemptTimeIsRejected() {
        // GIVEN a discovery status without the attempt time
        // WHEN it is inserted
        // THEN the attempt check constraint rejects it
        assertThatThrownBy(() -> insertDiscovery("success", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_discovery_attempt_check");
    }

    @Test
    void attemptTimeWithoutDiscoveryStatusIsRejected() {
        // GIVEN an attempt time without the discovery status
        // WHEN it is inserted
        // THEN the attempt check constraint rejects it
        assertThatThrownBy(() -> insertDiscovery(null, OffsetDateTime.now()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_discovery_attempt_check");
    }

    @Test
    void neverAttemptedRowWithNextTimeIsRejected() {
        // GIVEN a row without a discovery status but with a next discovery time
        // WHEN it is inserted
        // THEN the schedule check constraint rejects it
        assertThatThrownBy(() -> dsl.insertInto(INDEX_PLAN)
                        .set(INDEX_PLAN.DOMAIN, "example.com")
                        .set(INDEX_PLAN.NEXT_DISCOVERY_AT, OffsetDateTime.now())
                        .execute())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_discovery_schedule_check");
    }

    @Test
    void neverAttemptedRowWithFailuresIsRejected() {
        // GIVEN a row without a discovery status but with failures
        // WHEN it is inserted
        // THEN the schedule check constraint rejects it
        assertThatThrownBy(() -> dsl.insertInto(INDEX_PLAN)
                        .set(INDEX_PLAN.DOMAIN, "example.com")
                        .set(INDEX_PLAN.DISCOVERY_FAILURES, 1)
                        .execute())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_discovery_schedule_check");
    }

    @Test
    void negativeFailuresAreRejected() {
        // GIVEN a checked row with a negative failure counter
        // WHEN it is inserted
        // THEN the failures check constraint rejects it
        assertThatThrownBy(() -> dsl.insertInto(INDEX_PLAN)
                        .set(INDEX_PLAN.DOMAIN, "example.com")
                        .set(INDEX_PLAN.DISCOVERY_STATUS, "failed")
                        .set(INDEX_PLAN.LAST_DISCOVERY_AT, OffsetDateTime.now())
                        .set(INDEX_PLAN.DISCOVERY_FAILURES, -1)
                        .execute())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_discovery_failures_check");
    }

    @Test
    void retiredRowIsAccepted() {
        // GIVEN a failed row with failures and no next time
        // WHEN it is inserted
        dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "example.com")
                .set(INDEX_PLAN.DISCOVERY_STATUS, "failed")
                .set(INDEX_PLAN.LAST_DISCOVERY_AT, OffsetDateTime.now())
                .set(INDEX_PLAN.DISCOVERY_FAILURES, 6)
                .execute();

        // THEN it is stored
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(1);
    }

    private void insertDomain(String domain) {
        dsl.insertInto(INDEX_PLAN).set(INDEX_PLAN.DOMAIN, domain).execute();
    }

    private void insertDiscovery(String discoveryStatus, OffsetDateTime lastDiscoveryAt) {
        dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "status-" + discoveryStatus + "-" + System.nanoTime() + ".com")
                .set(INDEX_PLAN.DISCOVERY_STATUS, discoveryStatus)
                .set(INDEX_PLAN.LAST_DISCOVERY_AT, lastDiscoveryAt)
                .execute();
    }
}
