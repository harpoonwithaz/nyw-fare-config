document.addEventListener("DOMContentLoaded", function () {
    const tableEl = document.getElementById("availabilityTable");
    const stagedAvailabilityDrafts = {
        siteCode: tableEl?.getAttribute("data-site") || "",
        destCode: tableEl?.getAttribute("data-dest") || "ALL",
        routeCode: tableEl?.getAttribute("data-route") || "ALL",
        drafts: {},
        isDirty: false
    };

    const btnSave = document.getElementById("btnSaveAvailabilityDrafts");
    const btnDiscard = document.getElementById("discardDraftsBtn");
    const btnDiscardSaved = document.getElementById("btnDiscardSavedDrafts");
    const btnOpenConditionModal = document.getElementById("btnOpenConditionModal");
    const changesCounter = document.getElementById("changesCounter");
    const alertBanner = document.getElementById("availabilityAlert");
    const alertText = document.getElementById("availabilityAlertText");

    function readCsrfHeaders(includeJson = true) {
        const csrfToken = document.querySelector('meta[name="_csrf"]')?.getAttribute("content");
        const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.getAttribute("content");
        const headers = includeJson ? { "Content-Type": "application/json" } : {};
        if (csrfToken && csrfHeader) {
            headers[csrfHeader] = csrfToken;
        }
        return headers;
    }

    function formatTargetLabel(productCode) {
        const destDisplay = stagedAvailabilityDrafts.destCode === "ALL"
            ? "All Destinations"
            : stagedAvailabilityDrafts.destCode;
        return `Product: ${productCode} | Origin: ${stagedAvailabilityDrafts.siteCode} | Dest: ${destDisplay}`;
    }

    function showBanner(message, variant = "info") {
        if (!alertBanner || !alertText) return;
        alertText.textContent = message;
        alertBanner.className = `alert alert-${variant} alert-dismissible fade show mb-3 shadow-sm`;
    }

    function findFirstEditableProduct() {
        for (const row of document.querySelectorAll("tr[data-product]")) {
            const configBtn = row.querySelector(".btn-configure-rule");
            if (configBtn && !configBtn.disabled) {
                return row.getAttribute("data-product");
            }
        }
        return null;
    }

    function syncTopConditionModalButton() {
        if (!btnOpenConditionModal) return;
        const firstEditable = findFirstEditableProduct();
        btnOpenConditionModal.disabled = firstEditable === null;
    }

    function syncSavedRowAttributes(savedDrafts) {
        Object.values(savedDrafts).forEach(draft => {
            const row = document.querySelector(`tr[data-product="${draft.productCode}"]`);
            if (!row) return;

            const isPhasedOut = Boolean(draft.phasedOut);
            row.setAttribute("data-base-available", String(Boolean(!isPhasedOut && draft.available)));
            if (draft.phasedOut !== undefined && draft.phasedOut !== null) {
                row.setAttribute("data-phased-out", String(draft.phasedOut));
            }
            if (draft.clearCondition) {
                row.setAttribute("data-condition-type", "");
                row.setAttribute("data-days", "");
                row.setAttribute("data-start-time", "");
                row.setAttribute("data-end-time", "");
                row.setAttribute("data-start-date", "");
                row.setAttribute("data-end-date", "");
            } else if (draft.conditionType) {
                row.setAttribute("data-condition-type", draft.conditionType);
                row.setAttribute("data-days", Array.isArray(draft.daysOfWeek) ? draft.daysOfWeek.join(",") : "");
                row.setAttribute("data-start-time", draft.startTime ? draft.startTime.slice(0, 5) : "");
                row.setAttribute("data-end-time", draft.endTime ? draft.endTime.slice(0, 5) : "");
                row.setAttribute("data-start-date", draft.startDate || "");
                row.setAttribute("data-end-date", draft.endDate || "");
            }
        });
        syncTopConditionModalButton();
    }

    function ensureDraft(productCode) {
        if (!stagedAvailabilityDrafts.drafts[productCode]) {
            const toggleEl = document.getElementById(`toggle-${productCode}`);
            const row = document.querySelector(`tr[data-product="${productCode}"]`);
            const isPhasedOut = row?.getAttribute("data-phased-out") === "true";
            const baseAvailableAttr = row?.getAttribute("data-base-available");
            const baseAvailable = baseAvailableAttr !== null
                ? baseAvailableAttr === "true"
                : (toggleEl ? toggleEl.checked : true);

            stagedAvailabilityDrafts.drafts[productCode] = {
                siteCode: stagedAvailabilityDrafts.siteCode,
                routeCode: stagedAvailabilityDrafts.routeCode,
                productCode: productCode,
                available: baseAvailable,
                phasedOut: isPhasedOut
            };
        }
        return stagedAvailabilityDrafts.drafts[productCode];
    }

    // --- 1. Availability toggle switches ---
    document.querySelectorAll(".availability-toggle").forEach(toggle => {
        toggle.addEventListener("change", function () {
            const productCode = this.getAttribute("data-product");
            const isAvailable = this.checked;

            const row = this.closest("tr");
            const statusLabel = row?.querySelector(".status-label");
            if (statusLabel) {
                statusLabel.textContent = isAvailable ? "Available" : "Unavailable";
            }

            const draft = ensureDraft(productCode);
            draft.available = isAvailable;

            markRowStaged(row);
            enableSaveButton();
        });
    });

    // --- 1b. CLIENT_SERVICES permanent phase-out / reactivate buttons ---
    document.querySelectorAll(".phased-out-toggle").forEach(btn => {
        btn.addEventListener("click", function () {
            const productCode = this.getAttribute("data-product");
            const nextPhasedOut = this.getAttribute("data-next-phased-out") === "true";
            const row = this.closest("tr");
            const toggleEl = document.getElementById(`toggle-${productCode}`);
            const statusLabel = row?.querySelector(".status-label");

            const draft = ensureDraft(productCode);
            draft.phasedOut = nextPhasedOut;

            if (nextPhasedOut) {
                draft.available = false;
                if (toggleEl) {
                    toggleEl.checked = false;
                    toggleEl.disabled = true;
                }
                if (statusLabel) statusLabel.textContent = "Phased Out";
                this.setAttribute("data-next-phased-out", "false");
                this.className = "btn btn-sm btn-outline-success phased-out-toggle";
                this.innerHTML = `<i class="bi bi-arrow-counterclockwise me-1"></i> Reactivate`;
            } else {
                draft.available = true;
                if (toggleEl) {
                    toggleEl.checked = true;
                    toggleEl.disabled = false;
                }
                if (statusLabel) statusLabel.textContent = "Available";
                this.setAttribute("data-next-phased-out", "true");
                this.className = "btn btn-sm btn-outline-danger phased-out-toggle";
                this.innerHTML = `<i class="bi bi-slash-circle me-1"></i> Phase Out`;
            }

            if (row) {
                row.setAttribute("data-phased-out", String(nextPhasedOut));
            }

            markRowStaged(row);
            enableSaveButton();
        });
    });

    // --- 2. Temporal Condition Builder Modal ---
    const typeRecurring = document.getElementById("typeRecurring");
    const typePromo = document.getElementById("typePromo");
    const sectionDaysOfWeek = document.getElementById("sectionDaysOfWeek");
    const sectionTimeRange = document.getElementById("sectionTimeRange");
    const sectionDateRange = document.getElementById("sectionDateRange");
    const modalValidationError = document.getElementById("modalValidationError");

    function showModalError(msg) {
        if (!modalValidationError) {
            showBanner(msg, "warning");
            return;
        }
        modalValidationError.textContent = msg;
        modalValidationError.classList.remove("d-none");
    }

    function clearModalError() {
        if (modalValidationError) {
            modalValidationError.textContent = "";
            modalValidationError.classList.add("d-none");
        }
    }

    function updateModalVisibility(clearPromoTimes = false) {
        clearModalError();
        if (typeRecurring && typeRecurring.checked) {
            sectionDaysOfWeek?.classList.remove("d-none");
            sectionDateRange?.classList.add("d-none");
            sectionTimeRange?.classList.remove("d-none");
            const inputStartTime = document.getElementById("inputStartTime");
            const inputEndTime = document.getElementById("inputEndTime");
            if (inputStartTime && !inputStartTime.value) inputStartTime.value = "06:00";
            if (inputEndTime && !inputEndTime.value) inputEndTime.value = "22:00";
        } else if (typePromo && typePromo.checked) {
            sectionDaysOfWeek?.classList.add("d-none");
            sectionDateRange?.classList.remove("d-none");
            sectionTimeRange?.classList.remove("d-none");
            if (clearPromoTimes) {
                const inputStartTime = document.getElementById("inputStartTime");
                const inputEndTime = document.getElementById("inputEndTime");
                if (inputStartTime) inputStartTime.value = "";
                if (inputEndTime) inputEndTime.value = "";
            }
        }
    }

    if (typeRecurring && typePromo) {
        typeRecurring.addEventListener("change", () => updateModalVisibility(false));
        typePromo.addEventListener("change", () => updateModalVisibility(true));
    }

    function openModalForProduct(productCode) {
        if (!productCode) return;
        clearModalError();
        document.getElementById("modalProductCode").value = productCode;
        document.getElementById("modalTargetLabel").textContent = formatTargetLabel(productCode);

        const staged = stagedAvailabilityDrafts.drafts[productCode];
        const row = document.querySelector(`tr[data-product="${productCode}"]`);

        const conditionType = staged?.conditionType
            || row?.getAttribute("data-condition-type")
            || "RECURRING_WEEKLY";

        const daysList = staged?.daysOfWeek
            ?? (row?.getAttribute("data-days")
                ? row.getAttribute("data-days").split(",").map(v => parseInt(v, 10)).filter(n => !isNaN(n))
                : [1, 2, 3, 4, 5]);

        const isPromo = conditionType === "TEMPORARY_PROMO";
        const defaultStart = isPromo ? "" : "06:00";
        const defaultEnd = isPromo ? "" : "22:00";

        const startTimeRaw = staged?.startTime !== undefined
            ? (staged.startTime ? staged.startTime.slice(0, 5) : "")
            : (row?.getAttribute("data-start-time") || defaultStart);
        const endTimeRaw = staged?.endTime !== undefined
            ? (staged.endTime ? staged.endTime.slice(0, 5) : "")
            : (row?.getAttribute("data-end-time") || defaultEnd);

        const startDateRaw = staged?.startDate ?? (row?.getAttribute("data-start-date") || "");
        const endDateRaw = staged?.endDate ?? (row?.getAttribute("data-end-date") || "");

        if (isPromo && typePromo) {
            typePromo.checked = true;
        } else if (typeRecurring) {
            typeRecurring.checked = true;
        }

        document.querySelectorAll(".day-checkbox").forEach(cb => {
            cb.checked = daysList.includes(parseInt(cb.value, 10));
        });

        const inputStartTime = document.getElementById("inputStartTime");
        const inputEndTime = document.getElementById("inputEndTime");
        const inputStartDate = document.getElementById("inputStartDate");
        const inputEndDate = document.getElementById("inputEndDate");

        if (inputStartTime) inputStartTime.value = startTimeRaw;
        if (inputEndTime) inputEndTime.value = endTimeRaw;
        if (inputStartDate) inputStartDate.value = startDateRaw;
        if (inputEndDate) inputEndDate.value = endDateRaw;

        updateModalVisibility(false);
    }

    syncTopConditionModalButton();
    if (btnOpenConditionModal) {
        btnOpenConditionModal.addEventListener("click", function () {
            const targetProduct = findFirstEditableProduct();
            if (targetProduct) {
                openModalForProduct(targetProduct);
            }
        });
    }

    document.querySelectorAll(".btn-configure-rule").forEach(btn => {
        btn.addEventListener("click", function () {
            const productCode = this.getAttribute("data-product");
            openModalForProduct(productCode);
        });
    });

    const btnApplyCondition = document.getElementById("btnApplyCondition");
    if (btnApplyCondition) {
        btnApplyCondition.addEventListener("click", function () {
            clearModalError();
            const productCode = document.getElementById("modalProductCode")?.value?.trim() || "";
            if (!productCode) return;

            const conditionType = document.querySelector('input[name="conditionType"]:checked')?.value || "RECURRING_WEEKLY";

            const selectedDays = Array.from(document.querySelectorAll(".day-checkbox:checked"))
                .map(cb => parseInt(cb.value, 10));
            const startTime = document.getElementById("inputStartTime")?.value?.trim() || "";
            const endTime = document.getElementById("inputEndTime")?.value?.trim() || "";
            const startDate = document.getElementById("inputStartDate")?.value?.trim() || "";
            const endDate = document.getElementById("inputEndDate")?.value?.trim() || "";

            if (conditionType === "RECURRING_WEEKLY" && selectedDays.length === 0) {
                showModalError("Select at least one active day of the week for a recurring weekly schedule.");
                return;
            }

            if (conditionType === "TEMPORARY_PROMO" && (!startDate || !endDate)) {
                showModalError("Both Effective Start Date and Effective End Date are required for a temporary promo.");
                return;
            }

            if (conditionType === "TEMPORARY_PROMO" && endDate < startDate) {
                showModalError("Effective End Date cannot be earlier than Effective Start Date.");
                return;
            }

            const draft = ensureDraft(productCode);
            draft.clearCondition = false;
            draft.conditionType = conditionType;
            draft.startTime = startTime || null;
            draft.endTime = endTime || null;

            if (conditionType === "TEMPORARY_PROMO") {
                draft.daysOfWeek = [];
                draft.startDate = startDate || null;
                draft.endDate = endDate || null;
            } else {
                draft.daysOfWeek = selectedDays;
                draft.startDate = null;
                draft.endDate = null;
            }

            const row = document.querySelector(`tr[data-product="${productCode}"]`);
            if (row) {
                const badgeContainer = row.querySelector(".temporal-condition-badge-container");
                if (badgeContainer) {
                    const timeSuffix = (startTime && endTime) ? ` (${startTime.slice(0, 5)}-${endTime.slice(0, 5)})` : "";
                    const badgeText = conditionType === "RECURRING_WEEKLY"
                        ? `${selectedDays.length} Days${timeSuffix}`
                        : `Promo (${startDate} to ${endDate})${timeSuffix}`;
                    badgeContainer.innerHTML = `
                        <span class="badge bg-warning-subtle text-warning-emphasis border border-warning condition-badge">
                            <i class="bi bi-clock-history me-1"></i>${badgeText}
                        </span>
                    `;
                }
                markRowStaged(row);
            }

            enableSaveButton();

            const modalEl = document.getElementById("conditionBuilderModal");
            const modalInstance = bootstrap.Modal.getInstance(modalEl);
            if (modalInstance) modalInstance.hide();
        });
    }

    const btnClearCondition = document.getElementById("btnClearCondition");
    if (btnClearCondition) {
        btnClearCondition.addEventListener("click", function () {
            clearModalError();
            const productCode = document.getElementById("modalProductCode")?.value?.trim() || "";
            if (!productCode) return;

            const draft = ensureDraft(productCode);
            draft.clearCondition = true;
            draft.conditionType = null;
            draft.daysOfWeek = [];
            draft.startTime = null;
            draft.endTime = null;
            draft.startDate = null;
            draft.endDate = null;

            const row = document.querySelector(`tr[data-product="${productCode}"]`);
            if (row) {
                const badgeContainer = row.querySelector(".temporal-condition-badge-container");
                if (badgeContainer) {
                    badgeContainer.innerHTML = `
                        <span class="badge border px-2 py-1 condition-badge bg-secondary-subtle text-secondary border-secondary-subtle">
                            <i class="bi bi-clock-history me-1"></i>All Days Active
                        </span>
                    `;
                }
                markRowStaged(row);
            }

            enableSaveButton();

            const modalEl = document.getElementById("conditionBuilderModal");
            const modalInstance = bootstrap.Modal.getInstance(modalEl);
            if (modalInstance) modalInstance.hide();
        });
    }

    // --- 3. Staging, discard & save ---
    function markRowStaged(row) {
        if (!row) return;
        const stagedBadge = row.querySelector(".staged-badge");
        if (stagedBadge) {
            stagedBadge.className = "badge bg-warning-subtle text-warning-emphasis border border-warning staged-badge";
            stagedBadge.innerHTML = `<i class="bi bi-pencil-fill me-1"></i>UNSAVED CHANGE`;
        }
    }

    function enableSaveButton() {
        stagedAvailabilityDrafts.isDirty = true;
        const count = Object.keys(stagedAvailabilityDrafts.drafts).length;
        if (changesCounter) {
            changesCounter.textContent = String(count);
        }
        if (btnSave) {
            btnSave.classList.remove("disabled");
            btnSave.removeAttribute("disabled");
        }
        if (btnDiscard) {
            btnDiscard.classList.remove("disabled");
            btnDiscard.removeAttribute("disabled");
        }
        showBanner(
            'You have unsaved changes. Click "Save Availability Drafts" to save them to staged drafts.',
            "info"
        );
    }

    if (btnDiscard) {
        btnDiscard.addEventListener("click", function () {
            stagedAvailabilityDrafts.isDirty = false;
            window.location.reload();
        });
    }

    if (btnDiscardSaved) {
        btnDiscardSaved.addEventListener("click", function () {
            const params = new URLSearchParams({
                site: stagedAvailabilityDrafts.siteCode,
                route: stagedAvailabilityDrafts.routeCode
            });
            fetch(`/availability/api/discard?${params.toString()}`, {
                method: "POST",
                headers: readCsrfHeaders(false)
            })
            .then(async response => {
                const body = await response.json().catch(() => ({}));
                if (!response.ok) {
                    throw new Error(body.message || `Failed to discard staged drafts (${response.status}).`);
                }
                stagedAvailabilityDrafts.isDirty = false;
                window.location.reload();
            })
            .catch(error => {
                showBanner(error.message || "Error discarding staged drafts.", "danger");
            });
        });
    }

    if (btnSave) {
        btnSave.addEventListener("click", function () {
            const snapshot = { ...stagedAvailabilityDrafts.drafts };
            const payload = Object.values(snapshot);
            if (payload.length === 0) return;

            btnSave.classList.add("disabled");
            btnSave.setAttribute("disabled", "true");

            fetch("/availability/api/stage", {
                method: "POST",
                headers: readCsrfHeaders(true),
                body: JSON.stringify(payload)
            })
            .then(async response => {
                const body = await response.json().catch(() => ({}));
                if (!response.ok) {
                    throw new Error(body.message || `Server rejected changes (${response.status}).`);
                }
                return body;
            })
            .then(data => {
                syncSavedRowAttributes(snapshot);
                stagedAvailabilityDrafts.isDirty = false;
                stagedAvailabilityDrafts.drafts = {};
                if (changesCounter) changesCounter.textContent = "0";
                if (btnDiscard) btnDiscard.setAttribute("disabled", "true");
                if (btnDiscardSaved) btnDiscardSaved.removeAttribute("disabled");

                showBanner(data.message || "Availability rules saved to staged drafts.", "success");

                document.querySelectorAll(".staged-badge").forEach(badge => {
                    if (badge.textContent.includes("UNSAVED")) {
                        badge.className = "badge bg-info-subtle text-info-emphasis border border-info-subtle staged-badge";
                        badge.innerHTML = `<i class="bi bi-check2-square me-1"></i>Staged`;
                    }
                });
            })
            .catch(error => {
                console.error("Save error:", error);
                btnSave.classList.remove("disabled");
                btnSave.removeAttribute("disabled");
                showBanner(error.message || "Error saving availability changes.", "danger");
            });
        });
    }

    // --- 4. Unsaved-changes navigation & filter guard ---
    function bindNavigationGuards() {
        let pendingLeaveAction = null;
        const unsavedModalEl = document.getElementById("unsavedNavigationModal");
        const unsavedModal = unsavedModalEl ? new bootstrap.Modal(unsavedModalEl) : null;
        const btnConfirmLeave = document.getElementById("btnConfirmLeavePage");

        function guardLeave(actionFn) {
            if (!stagedAvailabilityDrafts.isDirty) {
                actionFn();
                return;
            }
            pendingLeaveAction = actionFn;
            if (unsavedModal) {
                unsavedModal.show();
            } else if (window.confirm("You have unsaved availability changes that will be lost. Are you sure you want to leave?")) {
                stagedAvailabilityDrafts.isDirty = false;
                actionFn();
            }
        }

        if (btnConfirmLeave) {
            btnConfirmLeave.addEventListener("click", function () {
                stagedAvailabilityDrafts.isDirty = false;
                if (unsavedModal) unsavedModal.hide();
                if (typeof pendingLeaveAction === "function") {
                    const fn = pendingLeaveAction;
                    pendingLeaveAction = null;
                    fn();
                }
            });
        }

        document.querySelectorAll("aside a.nav-link, aside a[href], header a[href]").forEach(link => {
            link.addEventListener("click", function (event) {
                const href = this.getAttribute("href");
                if (!href || href.startsWith("#") || !stagedAvailabilityDrafts.isDirty) return;
                event.preventDefault();
                guardLeave(() => { window.location.href = href; });
            });
        });

        const filterForm = document.getElementById("availabilityFilterForm");
        ["siteSelect", "destSelect", "pricingDateInput"].forEach(id => {
            const control = document.getElementById(id);
            if (!control || !filterForm) return;
            let previousValue = control.value;
            control.addEventListener("focus", () => { previousValue = control.value; });
            control.addEventListener("change", function () {
                if (!stagedAvailabilityDrafts.isDirty) {
                    filterForm.submit();
                    return;
                }
                const nextValue = control.value;
                control.value = previousValue;
                guardLeave(() => {
                    control.value = nextValue;
                    filterForm.submit();
                });
            });
        });

        const tenantSelect = document.getElementById("globalTenantSelect");
        if (tenantSelect && tenantSelect.form) {
            let prevTenant = tenantSelect.value;
            tenantSelect.addEventListener("focus", () => { prevTenant = tenantSelect.value; });
            tenantSelect.onchange = null;
            tenantSelect.removeAttribute("onchange");
            tenantSelect.addEventListener("change", function () {
                if (!stagedAvailabilityDrafts.isDirty) {
                    tenantSelect.form.submit();
                    return;
                }
                const nextTenant = tenantSelect.value;
                tenantSelect.value = prevTenant;
                guardLeave(() => {
                    tenantSelect.value = nextTenant;
                    tenantSelect.form.submit();
                });
            });
        }

        window.addEventListener("beforeunload", function (event) {
            if (stagedAvailabilityDrafts.isDirty) {
                event.preventDefault();
                event.returnValue = "";
            }
        });
    }

    bindNavigationGuards();
});