package ca.sfu.cmpt276.nywfareconfig.fare.dto;

import java.util.List;

import ca.sfu.cmpt276.nywfareconfig.fare.model.FareCell;

// Represents the unified 2D matrix structure consumed directly by the Thymeleaf template.
public class FareGrid {
    private List<CatalogOption> columnHeaders;
    private List<CatalogOption> rowHeaders;
    private List<List<FareCell>> rows;
    private List<RateTierSummary> rateTiers = List.of();

    public FareGrid() {
    }

    /*
     * Creates a FareGrid with an empty rate tier list (used in O-D mode).
     */
    public FareGrid(List<CatalogOption> columnHeaders, List<CatalogOption> rowHeaders, List<List<FareCell>> rows) {
        this(columnHeaders, rowHeaders, rows, List.of());
    }

    /*
     * Creates a FareGrid with matrix data and derived zonal rate tier summaries.
     */
    public FareGrid(
            List<CatalogOption> columnHeaders,
            List<CatalogOption> rowHeaders,
            List<List<FareCell>> rows,
            List<RateTierSummary> rateTiers) {
        this.columnHeaders = columnHeaders;
        this.rowHeaders = rowHeaders;
        this.rows = rows;
        this.rateTiers = rateTiers == null ? List.of() : List.copyOf(rateTiers);
    }

    public List<RateTierSummary> getRateTiers() {
        return rateTiers;
    }

    public void setRateTiers(List<RateTierSummary> rateTiers) {
        this.rateTiers = rateTiers == null ? List.of() : List.copyOf(rateTiers);
    }

    public List<CatalogOption> getColumnHeaders() {
        return columnHeaders;
    }

    public void setColumnHeaders(List<CatalogOption> columnHeaders) {
        this.columnHeaders = columnHeaders;
    }

    public List<CatalogOption> getRowHeaders() {
        return rowHeaders;
    }

    public void setRowHeaders(List<CatalogOption> rowHeaders) {
        this.rowHeaders = rowHeaders;
    }

    public List<List<FareCell>> getRows() {
        return rows;
    }

    public void setRows(List<List<FareCell>> rows) {
        this.rows = rows;
    }

}
