package ca.sfu.cmpt276.nywfareconfig.fare.dto;

import java.util.List;

import ca.sfu.cmpt276.nywfareconfig.fare.model.FareCell;

public class FareGrid {

    private List<CatalogOption> columnHeaders;
    private List<CatalogOption> rowHeaders;
    private List<List<FareCell>> rows;
    private List<RateTierSummary> rateTiers = List.of();
    private String nextTierCode = "TIER_A";
    private String nextTierDisplayName = "Tier A";

    /*
     * Creates an empty FareGrid instance.
     */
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
        setRateTiers(rateTiers);
    }

    /*
     * Returns the active rate tier summaries for zonal grids, or an empty list in O-D mode.
     */
    public List<RateTierSummary> getRateTiers() {
        return rateTiers;
    }

    /*
     * Sets the rate tier summaries and derives the next sequential tier code and label.
     */
    public void setRateTiers(List<RateTierSummary> rateTiers) {
        this.rateTiers = rateTiers == null ? List.of() : List.copyOf(rateTiers);
        this.nextTierCode = RateTierSummary.resolveNextTierCode(this.rateTiers);
        this.nextTierDisplayName = RateTierSummary.formatDisplayName(this.nextTierCode);
    }

    /*
     * Returns the next available tier code (e.g., TIER_D) for zonal rate tier creation.
     */
    public String getNextTierCode() {
        return nextTierCode;
    }

    /*
     * Returns the human-readable label (e.g., Tier D) for the next available rate tier.
     */
    public String getNextTierDisplayName() {
        return nextTierDisplayName;
    }

    /*
     * Returns the column axis catalog options.
     */
    public List<CatalogOption> getColumnHeaders() {
        return columnHeaders;
    }

    /*
     * Sets the column axis catalog options.
     */
    public void setColumnHeaders(List<CatalogOption> columnHeaders) {
        this.columnHeaders = columnHeaders;
    }

    /*
     * Returns the row axis catalog options.
     */
    public List<CatalogOption> getRowHeaders() {
        return rowHeaders;
    }

    /*
     * Sets the row axis catalog options.
     */
    public void setRowHeaders(List<CatalogOption> rowHeaders) {
        this.rowHeaders = rowHeaders;
    }

    /*
     * Returns the 2D matrix of FareCell instances.
     */
    public List<List<FareCell>> getRows() {
        return rows;
    }

    /*
     * Sets the 2D matrix of FareCell instances.
     */
    public void setRows(List<List<FareCell>> rows) {
        this.rows = rows;
    }
}