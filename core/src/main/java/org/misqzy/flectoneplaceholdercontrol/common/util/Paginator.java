package org.misqzy.flectoneplaceholdercontrol.common.util;

import java.util.List;

/**
 * Pure pagination helper matching FlectonePulse's list pagination semantics
 * ({@code current_page}, {@code last_page}, {@code prev_page}, {@code next_page},
 * and out-of-range {@code null_page} detection).
 */
public final class Paginator {

    private Paginator() {}

    public record Page<T>(
            List<T> items,
            int totalItems,
            int currentPage,
            int lastPage,
            int prevPage,
            int nextPage,
            int perPage
    ) {
        public boolean isEmpty() {
            return totalItems == 0;
        }

        public boolean isValid() {
            return totalItems > 0 && currentPage >= 1 && currentPage <= lastPage;
        }
    }

    public static <T> Page<T> paginate(List<T> all, int requestedPage, int perPage) {
        int safePerPage = Math.max(1, perPage);
        if (all == null || all.isEmpty()) {
            return new Page<>(List.of(), 0, requestedPage, 0, 1, 1, safePerPage);
        }
        int total = all.size();
        int lastPage = (total + safePerPage - 1) / safePerPage;
        if (requestedPage < 1 || requestedPage > lastPage) {
            return new Page<>(List.of(), total, requestedPage, lastPage, 1, 1, safePerPage);
        }
        int from = (requestedPage - 1) * safePerPage;
        int to = Math.min(total, from + safePerPage);
        int prevPage = requestedPage > 1 ? requestedPage - 1 : lastPage;
        int nextPage = requestedPage < lastPage ? requestedPage + 1 : 1;
        return new Page<>(List.copyOf(all.subList(from, to)), total, requestedPage, lastPage, prevPage, nextPage, safePerPage);
    }
}
