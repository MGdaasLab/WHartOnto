package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.service.JdbcStagingRowReader;
import com.mgdaas.whartonto.runtime.service.FunnelPreflight;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcStagingRowReaderTests {
    @Test
    void quotesEveryLocatorSegmentAndSelectsOnlyMappedColumns() {
        DataField id = field("customer_id");
        DataField name = field("display_name");

        String sql = JdbcStagingRowReader.buildSelectSql(
                "{\"catalog\":\"sales\",\"schema\":\"staging\",\"table\":\"customer.unified\"}",
                List.of(id, name, id),
                "\""
        );

        assertThat(sql).isEqualTo(
                "SELECT \"customer_id\", \"display_name\" FROM \"sales\".\"staging\".\"customer.unified\""
        );
    }

    @Test
    void supportsSqlServerQuotePairsAndRejectsUnsafeLocators() {
        assertThat(JdbcStagingRowReader.buildSelectSql(
                "{\"schema\":\"dbo\",\"table\":\"customers\"}",
                List.of(field("id")),
                "["
        )).isEqualTo("SELECT [id] FROM [dbo].[customers]");

        assertThatThrownBy(() -> JdbcStagingRowReader.buildSelectSql(
                "{\"schema\":\"staging\"}",
                List.of(field("id")),
                "\""
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void selectsPropertyAndLinkOnlyColumnsOnce() {
        String sql = JdbcStagingRowReader.buildSelectSql(
                "{\"schema\":\"staging\",\"table\":\"orders\"}",
                List.of(field("order_id"), field("customer_id"), field("customer_id")),
                "\""
        );

        assertThat(sql).isEqualTo(
                "SELECT \"order_id\", \"customer_id\" FROM \"staging\".\"orders\""
        );
    }

    @Test
    void selectsDeltaOperationFieldAlongsideMappedColumns() {
        DataField id = field("customer_id");
        DataField operation = field("operation");
        FunnelPreflight preflight = new FunnelPreflight(
                deltaVersion(), null, null, null, List.of(), List.of(id), List.of(), List.of(), List.of(), operation
        );

        assertThat(JdbcStagingRowReader.requestedFields(preflight))
                .extracting(DataField::getCode)
                .containsExactly("customer_id", "operation");
    }

    @Test
    void selectsDeltaOperationFieldOnlyOnceWhenAlreadyRequestedByCode() {
        DataField id = field("customer_id");
        DataField mappedOperation = field("operation");
        DataField operationField = field("operation");
        FunnelPreflight preflight = new FunnelPreflight(
                deltaVersion(), null, null, null,
                List.of(), List.of(id, mappedOperation), List.of(), List.of(), List.of(), operationField
        );

        assertThat(JdbcStagingRowReader.requestedFields(preflight))
                .extracting(DataField::getCode)
                .containsExactly("customer_id", "operation");
    }

    @Test
    void omitsOperationFieldForFullSnapshotPreflight() {
        DataField id = field("customer_id");
        DataField operation = field("operation");
        FunnelPreflight preflight = new FunnelPreflight(
                new DatasetVersion(), null, null, null, List.of(), List.of(id), List.of(), List.of(), List.of(), operation
        );

        assertThat(JdbcStagingRowReader.requestedFields(preflight))
                .extracting(DataField::getCode)
                .containsExactly("customer_id");
    }

    private DatasetVersion deltaVersion() {
        DatasetVersion version = new DatasetVersion();
        version.setBatchMode(DatasetBatchMode.UPSERT_DELTA);
        return version;
    }

    private DataField field(String code) {
        DataField field = new DataField();
        field.setCode(code);
        return field;
    }
}
