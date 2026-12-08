package com.diasec.diasec_backend.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.diasec.diasec_backend.dao.BizPartnerMapper;
import com.diasec.diasec_backend.util.ImageUtil;
import com.diasec.diasec_backend.util.PartnerGradeUtil;
import com.diasec.diasec_backend.vo.BizPartnerApplicationVo;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BizPartnerService {
    private final BizPartnerMapper bizPartnerMapper;
    private final ImageUtil imageUtil;
    private final SolapiService solapiService;

    public void apply(BizPartnerApplicationVo vo) {
        if (!vo.isContractAgreed()) throw new IllegalArgumentException("계약 동의 필수");
        if (bizPartnerMapper.countPendingByMember(vo.getMemberId()) > 0)
            throw new IllegalStateException("이미 검토 중인 신청이 있습니다.");

        var info = bizPartnerMapper.getMemberPartnerInfo(vo.getMemberId());
        if (info != null && "승인".equals(info.getStatus()))
            throw new IllegalStateException("이미 승인된 파트너입니다.");

        bizPartnerMapper.insertApplication(vo);
    }

    public Map<String, Object> getMyStatus(String memberId) {
        long cumulative = bizPartnerMapper.getCumulativeAmount(memberId);
        var info = bizPartnerMapper.getMemberPartnerInfo(memberId);
        boolean hasPending = bizPartnerMapper.countPendingByMember(memberId) > 0;

        String memberStatus = info != null ? info.getStatus() : null;
        String displayStatus;
        if ("승인".equals(memberStatus)) {
            displayStatus = "승인";
        } else if (hasPending) {
            displayStatus = "대기";
        } else if ("미승인".equals(memberStatus)) {
            displayStatus = "미승인";
        } else {
            displayStatus = "없음";
        }

        String grade = "승인".equals(displayStatus)
            ? PartnerGradeUtil.resolveGrade(cumulative)
            : null;
        int discount = grade != null ? PartnerGradeUtil.resolveDiscountPercent(grade) : 0;

        // 승인 파트너는 등급 실시간 반영
        if ("승인".equals(displayStatus) && grade != null && info != null
                && !grade.equals(info.getPartnerGrade())){
            bizPartnerMapper.updateMemberPartnerGrade(memberId, grade);
        }

        var latestApp = bizPartnerMapper.getLatestApplicationByMember(memberId);
        String adminReply = latestApp != null && latestApp.getAdminReply() != null
            ? latestApp.getAdminReply() : "";
        
        Map<String, Object> result = new HashMap<>();
        result.put("partnerStatus", displayStatus);
        result.put("partnerGrade", grade != null ? grade : "-");
        result.put("cumulativeAmount", cumulative);
        result.put("hasPendingApplication", hasPending);
        result.put("adminReply", adminReply);
        result.put("reviewedAt", latestApp != null ? latestApp.getReviewedAt() : null);
        result.put("discountPercent", discount);
        return result;
    }

    @Transactional 
    public void approve(Long id, String adminReply) {
        var app = bizPartnerMapper.getApplicationDetail(id);
        if (app == null) {
            throw new IllegalArgumentException("신청 정보를 찾을 수 없습니다.");
        }
        if (app.getMemberId() == null || app.getMemberId().isBlank()) {
            throw new IllegalStateException("회원 정보를 찾을 수 없습니다.");
        }
        
        bizPartnerMapper.approveApplication(id, adminReply);
        // 승인 시점 이후 주문부터 누적하므로 시작 등급은 신규
        bizPartnerMapper.updateMemberPartner(app.getMemberId(), "승인", "신규");
        sendResultSms(app.getPhone(), true);
    }

    @Transactional
    public void reject(Long id, String adminReply) {
        var app = bizPartnerMapper.getApplicationDetail(id);
        if (app == null) {
            throw new IllegalArgumentException("신청 정보를 찾을 수 없습니다.");
        }
        if (app.getMemberId() == null || app.getMemberId().isBlank()) {
            throw new IllegalStateException("회원 정보를 찾을 수 없습니다.");
        }
        bizPartnerMapper.rejectApplication(id, adminReply);
        bizPartnerMapper.updateMemberPartner(app.getMemberId(), "미승인", null);
        sendResultSms(app.getPhone(), false);
    }

    private void sendResultSms(String phone, boolean approved) {
        if (phone == null || phone.isBlank()) return;
        try {
            String msg = approved
                ? "[DIASEC KOREA]\n"
                    + "귀사의 업무제휴 신청이 승인되었습니다.\n"
                    + "지금부터 주문이 가능하며, 제휴 할인 10%가 자동 적용됩니다.\n"
                    + "감사합니다."
                : "[DIASEC KOREA]\n"
                    + "제휴 신청에 감사드립니다.\n"
                    + "내부 검토 결과, 현재 협업 방향성과 부합하지 않아 이번 제휴는 진행이 어렵습니다.\n"
                    + "향후 여건이 맞는 경우 다시 협의할 수 있기를 바랍니다.";
            solapiService.send(phone, msg);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public List<BizPartnerApplicationVo> getApplicationList() {
        return bizPartnerMapper.getApplicationList();
    }

    public BizPartnerApplicationVo getApplicationDetail(Long id) {
        BizPartnerApplicationVo vo = bizPartnerMapper.getApplicationDetail(id);
        if (vo == null) return null;
        long cumulative = bizPartnerMapper.getCumulativeAmount(vo.getMemberId());
        String grade = PartnerGradeUtil.resolveGrade(cumulative);
        vo.setCumulativeAmount(cumulative);
        vo.setPartnerGrade(grade);
        vo.setDiscountPercent(PartnerGradeUtil.resolveDiscountPercent(grade));
        return vo;
    }

    public int countPending() {
        return bizPartnerMapper.countPending();
    }

    // 신청글과 첨부만 삭제. 회원 파트너 권한은 유지
    @Transactional
    public void deleteApplication(Long id) {
        BizPartnerApplicationVo app = bizPartnerMapper.getApplicationDetail(id);
        if (app == null) {
            throw new IllegalArgumentException("신청 정보를 찾을 수 없습니다.");
        }

        int deleted = bizPartnerMapper.deleteApplication(id);
        if (deleted <= 0) {
            throw new IllegalStateException("신청글 삭제에 실패했습니다.");
        }

        if (app.getBusinessLicensePath() != null && !app.getBusinessLicensePath().isBlank()) {
            imageUtil.deleteImage(app.getBusinessLicensePath());
        }
    }

    /* 회원 파트너 권한만 제거. 신청글은 남김 */
    @Transactional 
    public void revokePartner(Long id) {
        BizPartnerApplicationVo app = bizPartnerMapper.getApplicationDetail(id);
        if (app == null) {
            throw new IllegalArgumentException("신청 정보를 찾을 수 없습니다.");
        }
        if (app.getMemberId() == null || app.getMemberId().isBlank()) {
            throw new IllegalStateException("회원 정보를 찾을 수 없습니다.");
        }
        bizPartnerMapper.clearMemberPartner(app.getMemberId());
    }
}