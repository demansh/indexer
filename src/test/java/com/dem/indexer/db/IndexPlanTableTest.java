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

        // THEN it gets an id and creation time, and the clearance columns stay empty
        assertThat(inserted.getId()).isNotNull();
        assertThat(inserted.getCreatedAt()).isNotNull();
        assertThat(inserted.getCanonicalUrl()).isNull();
        assertThat(inserted.getRobotsTxtUrl()).isNull();
        assertThat(inserted.getLastClearanceAt()).isNull();
        assertThat(inserted.getClearanceStatus()).isNull();
        assertThat(inserted.getClearanceError()).isNull();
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
    void unknownClearanceStatusIsRejected() {
        // GIVEN a clearance attempt with a status other than success or failed
        // WHEN it is inserted
        // THEN the status check constraint rejects it
        assertThatThrownBy(() -> insertClearance("unknown", OffsetDateTime.now()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_clearance_status_check");
    }

    @Test
    void successAndFailedClearanceStatusesAreAccepted() {
        // GIVEN clearance attempts with each allowed status
        // WHEN they are inserted
        insertClearance("success", OffsetDateTime.now());
        insertClearance("failed", OffsetDateTime.now());

        // THEN both rows are stored
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(2);
    }

    @Test
    void clearanceStatusWithoutAttemptTimeIsRejected() {
        // GIVEN a clearance status without the attempt time
        // WHEN it is inserted
        // THEN the attempt check constraint rejects it
        assertThatThrownBy(() -> insertClearance("success", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_clearance_attempt_check");
    }

    @Test
    void attemptTimeWithoutClearanceStatusIsRejected() {
        // GIVEN an attempt time without the clearance status
        // WHEN it is inserted
        // THEN the attempt check constraint rejects it
        assertThatThrownBy(() -> insertClearance(null, OffsetDateTime.now()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("index_plan_clearance_attempt_check");
    }

    private void insertDomain(String domain) {
        dsl.insertInto(INDEX_PLAN).set(INDEX_PLAN.DOMAIN, domain).execute();
    }

    private void insertClearance(String clearanceStatus, OffsetDateTime lastClearanceAt) {
        dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "status-" + clearanceStatus + "-" + System.nanoTime() + ".com")
                .set(INDEX_PLAN.CLEARANCE_STATUS, clearanceStatus)
                .set(INDEX_PLAN.LAST_CLEARANCE_AT, lastClearanceAt)
                .execute();
    }
}
