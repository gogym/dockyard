package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Paged request base class.
 */
@Data
public class PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Page number, starting at 1.
     */
    private Integer pageNum = 1;

    /**
     * Page size.
     */
    private Integer pageSize = 10;
}
