package com.tradegene.api_gateway.commandservice.domain.model;

import com.tradegene.api_gateway.base.BaseEntity;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * 게이트웨이 라우트 (tagw.apis 한 행). 칸 이름은 snake_case로 자동 대응함.
 * 등록/수정 기록 칸은 BaseEntity에 있고 저장할 때 자동으로 채워짐.
 */
@Data
@Table(schema = "tagw", name = "apis")
public class Api extends BaseEntity {

    @Id
    @Column("id")
    private Long apiId;                     // 라우트 번호 (DB가 매김)

    private String apiIdentification;       // 라우트 식별자 (예 API0000001)
    private String apiName;                 // 라우트 이름
    private String httpMethod;              // HTTP 메서드 (서비스 단위는 ALL)
    private String requestPath;             // 게이트웨이가 받을 요청 경로
    private String serviceName;             // 요청을 전달할 하위 서비스 이름

    private String cancelYn;                // 취소 여부 Y/N
}
