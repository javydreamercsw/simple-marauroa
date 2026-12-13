package com.reflexit.magiccards.core.model;

import java.util.Comparator;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AbstractSortOrderTest {

    @Test
    public void reversedUsesComparatorSemantics() {
        AbstractSortOrder order = new AbstractSortOrder() {
            @Override
            public void setSortField(ICardField sortField, boolean ascending) {
            }
        };
        Object first = new Object();
        Object second = new Object();

        int forward = Integer.signum(order.compare(first, second));
        Comparator reversed = order.reversed();

        assertEquals(-forward, Integer.signum(reversed.compare(first, second)));
    }
}
