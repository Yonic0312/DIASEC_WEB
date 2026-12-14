package com.diasec.diasec_backend.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;

@Data
public class MemberVo {
    private String id;
    private String name;
    private String phone;
    private String email;
    private String gender;
    private String birth;
    private String region;
    private boolean smsAgree;
    private boolean emailAgree;
    private String role;
    private int credit;
    private String createdAt;
    private String lastLoginAt;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String currentPassword;  // ✅ 현재 비밀번호 (회원 수정)

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String newPassword;      // ✅ 새 비밀번호 (회원 수정)

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String kakao_uid;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String naver_uid;
    
    // 업체 파트너 신청
    private String partnerStatus;
    private String partnerGrade;
    private String partnerApprovedAt;

    // 카카오 로그인
    private String nickname;   // 카카오 닉네임 저장용
    private String provider;   // 소셜 로그인 제공자 (예: "kakao")

}
