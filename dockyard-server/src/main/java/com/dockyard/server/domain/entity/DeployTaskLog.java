package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deploy task log entity (records command output line by line)
 */
@Data
@TableName("t_deploy_task_log")
public class DeployTaskLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Task ID
     */
    private Long taskId;

    /**
     * Line number (incrementing within the task)
     */
    private Integer lineNo;

    /**
     * Owning step number (NULL for task head/tail logs)
     */
    private Integer stepNo;

    /**
     * Log content (single line)
     */
    private String content;

    /**
     * Record time
     */
    private LocalDateTime logTime;
}
