package ca.sfu.cmpt276.nywfareconfig.alert.dto;

import java.util.Objects;

// One field of the live alert next to the same field in the draft that will replace it (Story 4.10)
public record ChangeRow(String field, String before, String after) {

    public boolean isChanged() {
        return !Objects.equals(before, after);
    }
}
