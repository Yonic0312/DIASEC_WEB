package com.diasec.diasec_backend.controller;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.diasec.diasec_backend.security.CustomUserDetails;
import com.diasec.diasec_backend.service.AdminOrderService;
import com.diasec.diasec_backend.service.CreditService;
import com.diasec.diasec_backend.service.MemberService;
import com.diasec.diasec_backend.service.OrderService;
import com.diasec.diasec_backend.service.ReviewService;
import com.diasec.diasec_backend.util.ImageUtil;
import com.diasec.diasec_backend.vo.CreditVo;
import com.diasec.diasec_backend.vo.MemberVo;
import com.diasec.diasec_backend.vo.OrderItemsVo;
import com.diasec.diasec_backend.vo.OrderVo;
import com.diasec.diasec_backend.vo.ReviewVo;


@RestController
@RequestMapping("/api/review")
@CrossOrigin(origins = "${custom.cors.origin}", allowCredentials = "true")
public class ReviewController {

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private CreditService creditService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private AdminOrderService adminOrderService;

    @Autowired
    private ImageUtil imageUtil;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired 
    private MemberService memberService;

    @Value("${file.upload.dir}")
    private String uploadDir;

    @Value("${file.access.url}")
    private String accessUrl;

    /** 후기 작성 가능 상태 확인 + 배송중이면 배송완료로 전환 */
    private ResponseEntity<?> prepareItemForReview(int itemId, Long expectedOid, String memberId) {
        OrderItemsVo item = orderService.selectOrderItemById((long) itemId);
        if (item == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("success", false, "message", "주문 상품을 찾을 수 없습니다."));
        }

        Long oid = item.getOid();
        if (expectedOid != null && !expectedOid.equals(oid)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("success", false, "message", "주문 정보가 일치하지 않습니다."));
        }

        OrderVo order = orderService.selectOrderByOid(oid);
        if (order == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("success", false, "message", "주문을 찾을 수 없습니다."));
        }

        if (memberId != null) {
            if (order.getId() == null || !memberId.equals(order.getId())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("success", false, "message", "본인 주문만 리뷰를 작성할 수 있습니다."));
            }
        }

        String status = item.getOrderStatus();
        if (!"배송중".equals(status) && !"배송완료".equals(status) && !"교환완료".equals(status)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("success", false, "message", "리뷰를 작성할 수 있는 주문 상태가 아닙니다."));
        }

        if ("배송중".equals(status)) {
            Map<String, Object> updated = adminOrderService.updateStatusWithSideEffects(
                item.getItemId(),
                "배송완료",
                order.getId(),
                0,
                oid
            );
            if (!Boolean.TRUE.equals(updated.get("success"))) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "배송완료 처리에 실패했습니다."));
            }
        }

        return null;
    }

    // 리뷰 작성 부분 목록 가져오기
    @GetMapping("/eligible")
    public ResponseEntity<?> getEligible() {
        String loginId = resolveLoginMemberId();
        if (loginId == null || loginId.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("success", false, "message", "로그인이 필요합니다."));
        }
        return ResponseEntity.ok(reviewService.getEligibleReviews(loginId));
    }

    /** 비회원: 주문번호 + 주문조회 비밀번호로 작성 가능한 배송중·배송완료·교환완료 상품 목록 */
    @PostMapping("/guest-eligible")
    public ResponseEntity<?> getGuestEligible(@RequestBody Map<String, String> req) {
        try {
            Long oid = Long.valueOf(req.get("oid"));
            String guestPassword = req.get("guestPassword");

            OrderVo order = orderService.selectOrderByOid(oid);
            if (order == null || order.getGuestPassword() == null || order.getGuestPassword().isBlank()) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("success", false, "message", "주문을 찾을 수 없습니다."));
            }
            if (guestPassword == null || !passwordEncoder.matches(guestPassword, order.getGuestPassword())) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("success", false, "message", "비밀번호가 일치하지 않습니다."));
            }

            return ResponseEntity.ok(reviewService.getEligibleReviewsByGuestOid(oid));
        } catch (NumberFormatException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("success", false, "message", "올바른 주문번호가 아닙니다."));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("success", false, "message", "조회에 실패했습니다."));
        }
    }
    
    // 리뷰 작성
    @PostMapping("/write")
    @Transactional
    public ResponseEntity<?> writeReview(
        @RequestParam("pid") Long pid,
        @RequestParam("id") String id,
        @RequestParam("itemId") int itemId,
        @RequestParam("rating") int rating,
        @RequestParam("title") String title,
        @RequestParam("content") String content,
        @RequestPart(value = "images", required = false) List<MultipartFile> images
    ) {
        try {
            String loginId = resolveLoginMemberId();
            if (loginId == null || loginId.isBlank()) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "로그인이 필요합니다."));
            }

            // 중복 리뷰/중복 적립 방지
            if (reviewService.existsReviewByItemId(itemId)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("success", false, "message", "이미 작성된 리뷰입니다."));
            }

            // 소유자 검사는 요청 id가 아니라 세션 아이디로
            ResponseEntity<?> prepError = prepareItemForReview(itemId, null, loginId);
            if (prepError != null) return prepError;

            OrderItemsVo item = orderService.selectOrderItemById((long) itemId);
            if (item.getPid() == null || !item.getPid().equals(pid)) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("success", false, "message", "주문 상품과 상품 번호가 일치하지 않습니다."));
            }

            Long oid = item.getOid();
            boolean rewardThisReview = reviewService.isFirstReviewOnOrder(oid);

            boolean hasImage = images != null && images.stream().anyMatch(file -> file != null && !file.isEmpty());
            if (!hasImage) {
                return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "리뷰 이미지를 최소 1장 이상 업로드해주세요."));
            }

            // 1. 후기 저장
            ReviewVo review = new ReviewVo();
            review.setPid(item.getPid());
            review.setId(loginId);
            review.setRating(rating);
            review.setTitle(title);
            review.setContent(content);
            review.setItem_id(itemId);
            reviewService.insertReview(review);
            
            // 2. 이미지 저장
            if (images != null) {
                for (MultipartFile file : images) {
                    if (!file.isEmpty()) {
                        // 이미지 저장 및 URL 반환
                        String imageUrl = imageUtil.saveImage(file, "review");
                        reviewService.insertReviewImage(review.getRid(), imageUrl);
                    }
                }
            }
            final int rewardAmount = rewardThisReview ? 5000 : 0;
            if (rewardAmount > 0) {
                CreditVo rewardCredit = new CreditVo();
                rewardCredit.setId(loginId);
                rewardCredit.setType("적립");
                rewardCredit.setAmount(rewardAmount);
                rewardCredit.setDescription("리뷰 작성 이벤트");
                rewardCredit.setOid(oid);
                creditService.insertCreditHistory(rewardCredit);
            }

            return ResponseEntity.ok().body(Map.of(
                "success", true,
                "rewardAmount", rewardAmount
            ));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("success", false));
        }
    }

    /** 비회원 리뷰 등록 (적립금 없음, 주문번호+비밀번호로 검증) */
    @PostMapping("/guest-write")
    @Transactional
    public ResponseEntity<?> writeGuestReview(
        @RequestParam("oid") Long oid,
        @RequestParam("guestPassword") String guestPassword,
        @RequestParam("pid") Long pid,
        @RequestParam("itemId") int itemId,
        @RequestParam("rating") int rating,
        @RequestParam("title") String title,
        @RequestParam("content") String content,
        @RequestPart(value = "images", required = false) List<MultipartFile> images
    ) {
        try {
            OrderVo order = orderService.selectOrderByOid(oid);
            if (order == null || order.getGuestPassword() == null || order.getGuestPassword().isBlank()) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("success", false, "message", "주문을 찾을 수 없습니다."));
            }
            if (guestPassword == null || !passwordEncoder.matches(guestPassword, order.getGuestPassword())) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("success", false, "message", "비밀번호가 일치하지 않습니다."));
            }

            if (reviewService.existsReviewByItemId(itemId)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("success", false, "message", "이미 작성된 리뷰입니다."));
            }

            ResponseEntity<?> prepError = prepareItemForReview(itemId, oid, null);
            if (prepError != null) return prepError;

            OrderItemsVo item = orderService.selectOrderItemById((long) itemId);
            if (item.getPid() == null || !item.getPid().equals(pid)) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("success", false, "message", "주문 상품과 상품 번호가 일치하지 않습니다."));
            }

            boolean hasImage = images != null && images.stream().anyMatch(file -> file != null && !file.isEmpty());
            if (!hasImage) {
                return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "리뷰 이미지를 최소 1장 이상 업로드해주세요."));
            }

            ReviewVo review = new ReviewVo();
            review.setPid(item.getPid());
            review.setId("");
            review.setRating(rating);
            review.setTitle(title);
            review.setContent(content);
            review.setItem_id(itemId);
            reviewService.insertReview(review);

            if (images != null) {
                for (MultipartFile file : images) {
                    if (!file.isEmpty()) {
                        String imageUrl = imageUtil.saveImage(file, "review");
                        reviewService.insertReviewImage(review.getRid(), imageUrl);
                    }
                }
            }

            return ResponseEntity.ok().body(Map.of(
                "success", true,
                "rewardAmount", 0
            ));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("success", false));
        }
    }

    // 리뷰 리스트 가져오기
    @GetMapping("/list")
    public ResponseEntity<List<ReviewVo>> getReviews(@RequestParam int pid) {
        return ResponseEntity.ok(reviewService.getReviewsByPid(pid));
    }

    // 리뷰 리스트 전체 가져오기 (공개)
    @GetMapping("/all")
    public ResponseEntity<List<ReviewVo>> getAllReviews() {
        return ResponseEntity.ok(reviewService.getAllReviews());
    }

    /** 관리자: 숨김 포함 전체 목록 */
    @GetMapping("/admin/all")
    public ResponseEntity<List<ReviewVo>> getAllReviewsAdmin() {
        return ResponseEntity.ok(reviewService.getAllReviewsAdmin());
    }

    // 리뷰 한 페이지씩 불러오기
    @GetMapping("/recent")
    public ResponseEntity<List<ReviewVo>> getRecentReviews(@RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(reviewService.getRecentReviews(limit));
    }

    /** 공개 리뷰 전체 건수·평균 별점 */
    @GetMapping("/stats")
    public ResponseEntity<?> getPublicReviewStats() {
        return ResponseEntity.ok(reviewService.getPublicReviewStats());
    }

    /** 관리자: 후기 이미지 한 장 삭제 */
    @PostMapping("/admin/image/delete")
    public ResponseEntity<?> deleteReviewImage(@RequestBody Map<String, Object> body) {
        try {
            Long rid = Long.valueOf(String.valueOf(body.get("rid")));
            String imageUrl = body.get("imageUrl") == null ? "" : String.valueOf(body.get("imageUrl"));
            reviewService.deleteReviewImage(rid, imageUrl);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("success", false, "message", "이미지 삭제에 실패했습니다."));
        }
    }

    /** 관리자: 후기 이미지 추가 */
    @PostMapping(value = "/admin/image", consumes = "multipart/form-data")
    public ResponseEntity<?> addReviewImages(
            @RequestParam("rid") Long rid,
            @RequestPart("images") List<MultipartFile> images
    ) {
        try {
            List<String> urls = reviewService.addReviewImages(rid, images);
            return ResponseEntity.ok(Map.of("success", true, "images", urls));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("success", false, "message", "이미지 추가에 실패했습니다."));
        }
    }

    /** 관리자: 후기 숨김/표시 */
    @PostMapping("/hide/{rid}")
    public ResponseEntity<?> setHidden(
            @PathVariable Long rid,
            @RequestBody Map<String, Object> body
    ) {
        try {
            boolean hidden = Boolean.parseBoolean(String.valueOf(body.getOrDefault("hidden", true)));
            reviewService.setReviewHidden(rid, hidden);
            return ResponseEntity.ok(Map.of("success", true, "hidden", hidden));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("success", false));
        }
    }

    // 리뷰 삭제 & 실제 이미지 삭제
    @DeleteMapping("/delete/{rid}")
    public ResponseEntity<?> deleteReview(@PathVariable Long rid) {
        try {
            reviewService.deleteReview(rid);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("success", false));
        }
    }

    private String resolveLoginMemberId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
            || "anonymousUser".equals(authentication.getPrincipal())) {
        return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof CustomUserDetails userDetails) {
            return userDetails.getMember().getId();
        }
        if (principal instanceof OAuth2User oAuth2User) {
            String provider = oAuth2User.getAttribute("provider");
            String providerUid = oAuth2User.getAttribute("providerUid");
            String email = oAuth2User.getAttribute("email");
            MemberVo member = memberService.findByProviderUid(provider, providerUid);
            if (member == null) member =memberService.findWebMemberByEmail(email);
            return member != null ? member.getId() : null;
        }
        return null;
    }
}
