package com.dockyard.server.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.page.PageInfo;

import java.util.function.Function;

/**
 * Generic paged response assembly utility: MyBatis-Plus page result → PageInfo.
 * <p>
 * The response assembly logic of paged queries across Managers (page number / total /
 * has next-previous page) converges here.
 */
public final class PageUtils {

    /**
     * Builds a paged response from a MyBatis-Plus page result, converting records one by
     * one via the converter.
     *
     * @param page      paged query result
     * @param converter entity → response DTO converter function
     */
    public static <E, T> PageInfo<T> of(Page<E> page, Function<? super E, T> converter) {
        return PageInfo.<T>builder()
                .pageNum((int) page.getCurrent())
                .pageSize((int) page.getSize())
                .total(page.getTotal())
                .totalPages((int) page.getPages())
                .list(page.getRecords().stream().map(converter).toList())
                .hasNextPage(page.getCurrent() < page.getPages())
                .hasPreviousPage(page.getCurrent() > 1)
                .build();
    }

    private PageUtils() {
    }
}
