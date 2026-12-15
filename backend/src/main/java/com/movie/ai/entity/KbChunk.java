package com.movie.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@TableName("kb_chunk")
public class KbChunk implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Integer id;

    @TableField("doc_name")
    private String docName;

    /** 条款标题，如「第二条 退票时间与手续费」 */
    private String heading;

    @TableField("chunk_index")
    private Integer chunkIndex;

    private String content;

    /** 预留：接入 embedding 后可存向量 JSON */
    private String embedding;

    @TableField("create_time")
    private LocalDateTime createTime;
}
