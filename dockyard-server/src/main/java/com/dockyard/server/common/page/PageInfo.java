package com.dockyard.server.common.page;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * Pagination envelope returned by list endpoints.
 *
 * @param <T> row type
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PageInfo<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Current page number (1-based) */
    private Integer pageNum;

    /** Page size */
    private Integer pageSize;

    /** Total row count */
    private Long total;

    /** Total page count */
    private Integer totalPages;

    /** Rows of the current page */
    private List<T> list;

    /** Whether a next page exists */
    private Boolean hasNextPage;

    /** Whether a previous page exists */
    private Boolean hasPreviousPage;
}
