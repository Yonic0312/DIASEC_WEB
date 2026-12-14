package com.diasec.diasec_backend.controller;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.server.ResponseStatusException;
import com.diasec.diasec_backend.security.CustomUserDetails;
import com.diasec.diasec_backend.vo.MemberVo;
import com.diasec.diasec_backend.service.MemberService;

import com.diasec.diasec_backend.dao.OrderMapper;
import com.diasec.diasec_backend.service.CartService;
import com.diasec.diasec_backend.service.CreditService;
import com.diasec.diasec_backend.service.OrderService;
import com.diasec.diasec_backend.service.ProductService;
import com.diasec.diasec_backend.util.ImageUtil;
import com.diasec.diasec_backend.vo.CreditVo;
import com.diasec.diasec_backend.vo.OrderItemFileVo;
import com.diasec.diasec_backend.vo.OrderItemsVo;
import com.diasec.diasec_backend.vo.OrderVo;

import lombok.RequiredArgsConstructor;

@CrossOrigin(origins = "${custom.cors.origin}", allowCredentials = "true")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/order")
public class OrderController {
    
    @Value("${file.upload.dir}")
    private String uploadDir;

    @Value("${file.access.url}")
    private String accessUrl;

    private final OrderService orderService;
    private final CartService cartService;
    private final CreditService creditService;
    private final ProductService productService;
    private final MemberService memberService;
    private final ImageUtil imageUtil;
    private final PasswordEncoder passwordEncoder;
    private final OrderMapper orderMapper;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<Long, Long> guestResetAt = new ConcurrentHashMap<>();
    private static final long GUEST_RESET_COOLDOWN_MS = 60_000L;

    // OrderForm 주문 저장    
    @PostMapping(value = "/insert", consumes = "multipart/form-data")
    public ResponseEntity<?> insertOrder(
        @RequestPart("orderJson") String orderJson,
        @RequestPart(value = "customFrameFiles", required = false) List<MultipartFile> customFrameFiles,
        @RequestPart(value = "customFramePreviewFiles", required = false) List<MultipartFile> customFramePreviewFiles
    ) {
        try {
            OrderVo ordervo = objectMapper.readValue(orderJson, OrderVo.class);

            // 주문 저장 전에 상품 판매량 1 올리기
            // for (int i = 0; i < ordervo.getItems().size(); i++) {
            //     productService.updateProductSales(ordervo.getItems().get(i).getPid());
            // }

            // 비회원 비밀번호 암호화
            if (ordervo.getGuestPassword() != null && !ordervo.getGuestPassword().isBlank()) {
                String encodedPw = passwordEncoder.encode(ordervo.getGuestPassword());
                ordervo.setGuestPassword(encodedPw);
            }

            orderService.insertOrder(ordervo, customFrameFiles, customFramePreviewFiles);
            boolean isBankTransfer = "무통장입금".equals(ordervo.getPaymentMethod());
            if (!isBankTransfer) {
                orderService.sendAdminOrderPaidSms(ordervo.getOid(), "즉시결제");
            }
            return ResponseEntity.ok(Map.of("success", true,
                                            "oid", ordervo.getOid()));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 주문 완료시 유저의 카트 목록 정리
    @PostMapping("/deleteList")
    public  ResponseEntity<?> deleteCartList(@RequestBody Map<String, Object> body) {
        String loginId = resolveLoginMemberId();
        if (loginId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("success", false, "message", "로그인이 필요합니다."));
        }

        List<Integer> cidList = (List<Integer>) body.get("cidList");

        try {
            cartService.deleteCartItems(loginId, cidList);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 주문내역 조회 리스트 가져오기
    @PostMapping("/list")
    public List<OrderVo> getOrderList(@RequestBody Map<String, String> body) {
        String memberId = resolveLoginMemberId();
        if (memberId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }

        String id = body.get("id");
        if (!memberId.equals(id)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "본인 주문만 조회할 수 있습니다.");
        }

        String startDate = body.get("startDate");
        String endDate = body.get("endDate");
        String status = body.get("status");

        return orderService.selectOrderListWithFilter(id, startDate, endDate, status);
    }

    // 주문내역 상세조회 (개별)
    @GetMapping("detail/{itemId}")
    public ResponseEntity<?> getOrderInfoDetail(
        @PathVariable Long itemId,
        @RequestParam(required = false) String guestPassword
    ) {
        OrderVo order = orderService.selectOrderInfoByItemId(itemId);
        String authError = verifyOrderViewAuth(order, guestPassword);
        if (authError != null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", authError));
        }
        return ResponseEntity.ok(sanitizeOrderForResponse(order));
    }

    // 주문내역 상세조회 (주문별 전체)
    @GetMapping("/detail/oid/{oid}")
    public ResponseEntity<?> getOrderDetail(
        @PathVariable Long oid,
        @RequestParam(required = false) String guestPassword
    ) {
        OrderVo order = orderService.selectOrderByOid(oid);
        String authError = verifyOrderViewAuth(order, guestPassword);
        if (authError != null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", authError));
        }
        return ResponseEntity.ok(sanitizeOrderForResponse(order));
    }

    // 주문내역 전체 취소
    @PostMapping("/cancel")
    public ResponseEntity<?> cancelOrderItem(@RequestBody Map<String, Object> body) {
        try {
            Long oid = Long.parseLong(body.get("oid").toString());
            String id = String.valueOf(body.get("id"));
            int usedCredit = (Integer)body.get("usedCredit");

            // 전체 취소 처리
            orderService.cancelAllOrderItems(oid);

            // 크레딧 반환
            if (usedCredit > 0) {
                CreditVo creditVo = new CreditVo();
                creditVo.setId(id);
                creditVo.setAmount(usedCredit);
                creditVo.setType("적립");
                creditVo.setDescription("주문 취소");
                creditVo.setOid(oid);
                
                creditService.insertCreditHistory(creditVo);
            }

            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/cancelRequest")
    public ResponseEntity<?> requestCancelOrder(@RequestBody Map<String, Object> body) {
        Long oid = Long.parseLong(body.get("oid").toString());
        try {
            orderService.requestCancelOrder(oid);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 주문 반품 신청
    @PostMapping(value="/claim", consumes = "multipart/form-data")
    public ResponseEntity<?> claim(
        @RequestParam Long itemId,
        @RequestParam String claimType,
        @RequestParam String reason,
        @RequestParam(required=false) String detail,

        @RequestParam(required=false) String bankName,
        @RequestParam(required=false) String accountNumber,
        @RequestParam(required=false) String accountHolder,

        @RequestPart(required=false) List<MultipartFile> images
    ) {
        Map<String, Object> result = new HashMap<>();
        try {
            OrderVo order = orderService.selectOrderInfoByItemId(itemId);
            String authError = verifyOrderViewAuth(order, null);
            if (authError != null) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("success", false, "message", authError));
            }

            String currentStatus = order.getItems().get(0).getOrderStatus();
            if (!isAdminUser() && !"배송완료".equals(currentStatus)) {
                return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "배송완료된 상품만 교환/반품 신청할 수 있습니다."));
            }

            OrderItemsVo vo = new OrderItemsVo();
            vo.setItemId(itemId);

            // 상태값 통일
            String status = "반품".equals(claimType) ? "반품신청" : "교환신청";
            vo.setOrderStatus(status);

            vo.setReason(reason);
            vo.setDetail(detail);

            if ("반품".equals(claimType)) {
                vo.setBankName(bankName);
                vo.setAccountNumber(accountNumber);
                vo.setAccountHolder(accountHolder);
            } else {
                vo.setBankName(null);
                vo.setAccountNumber(null);
                vo.setAccountHolder(null);
            }
            
            boolean success = orderService.processClaim(vo);
            if (!success) {
                return ResponseEntity.ok(Map.of(
                    "success", false,
                    "message", "교환/반품 요청 처리에 실패했습니다."
                ));
            }

            // 이미지 저장(없으면 그냥 통과)
            orderService.saveClaimImages(itemId, images);

            return ResponseEntity.ok(Map.of("success", true));
        }  catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.ok(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 주문내역 삭제
    @PostMapping("/delete")
    public ResponseEntity<?> deleteOrder(@RequestBody Map<String, Object> body) {
        try {
            Long oid = Long.parseLong(body.get("oid").toString());
            // 관리자 상세는 detail/{itemId} 조회 시 한 줄만 items에 넣으므로,
            // 요청 body의 items만 믿으면 같은 oid의 다른 맞춤액자 이미지가 디스크에 남음 → DB에서 oid 기준 전체 품목으로 삭제
            OrderVo existing = orderService.selectOrderByOid(oid);
            if (existing == null || existing.getItems() == null || existing.getItems().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", "주문을 찾을 수 없습니다."));
            }

            for (OrderItemsVo item : existing.getItems()) {
                if (!"customFrames".equals(item.getCategory())) {
                    continue;
                }
                String thumbnail = item.getThumbnail();
                String thumbnailPreview = item.getThumbnailPreview();

                if (thumbnail != null && !thumbnail.isBlank()) {
                    imageUtil.deleteImage(thumbnail);
                }
                if (thumbnailPreview != null && !thumbnailPreview.isBlank()) {
                    imageUtil.deleteImage(thumbnailPreview);
                }
            }

            orderService.deleteOrder(oid);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 비회원 조회
    @PostMapping("/guest-search")
    public ResponseEntity<?> guestSearch(@RequestBody Map<String, String> req) {
        String ordererPhone = req.get("ordererPhone");
        String guestPassword = req.get("guestPassword");

        try {
            if (ordererPhone == null || ordererPhone.isBlank()
                    || guestPassword == null || guestPassword.isBlank()) {
                return ResponseEntity.ok(Map.of("success", false, "message", "휴대폰 번호와 비밀번호를 입력해주세요."));
            }

            List<OrderVo> candidates = orderService.selectGuestOrdersByOrdererPhone(ordererPhone);
            List<OrderVo> matched = new ArrayList<>();

            for (OrderVo order : candidates) {
                if (order.getGuestPassword() != null
                        && passwordEncoder.matches(guestPassword, order.getGuestPassword())) {
                    matched.add(sanitizeOrderForResponse(order));
                }
            }

            if (matched.isEmpty()) {
                return ResponseEntity.ok(Map.of("success", false, "message", "조회된 주문이 없습니다."));
            }

            if (matched.size() == 1) {
                return ResponseEntity.ok(Map.of("success", true, "order", matched.get(0)));
            }

            return ResponseEntity.ok(Map.of("success", true, "orders", matched));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 비회원 주문 비밀번호 재설정. 평문 비밀번호는 수령인 문자로만 보낸다.
    @PostMapping("/guest-reset-password")
    public ResponseEntity<?> resetGuestPassword(@RequestBody Map<String, String> req) {
        try {
            Long oid = Long.valueOf(req.get("oid"));
            String phone = req.get("phone");

            OrderVo order = orderService.selectOrderByOid(oid);
            if (order == null || !samePhone(phone, order.getRecipientPhone())) {
                return ResponseEntity.ok(Map.of("success", false, "message", "주문번호 또는 휴대폰 번호가 일치하지 않습니다."));
            }
            if (order.getId() != null && !order.getId().isBlank()) {
                return ResponseEntity.ok(Map.of("success", false, "message", "비회원 주문만 비밀번호를 재발급할 수 있습니다."));
            }

            long now = System.currentTimeMillis();
            Long lastResetAt = guestResetAt.get(oid);
            if (lastResetAt != null && now - lastResetAt < GUEST_RESET_COOLDOWN_MS) {
                return ResponseEntity.ok(Map.of("success", false, "message", "잠시 후 다시 시도해 주세요."));
            }

            String newPassword = String.format("%06d", secureRandom.nextInt(900000) + 100000);
            orderService.sendGuestTempPasswordSms(order.getRecipientPhone(), oid, newPassword);
            orderService.updateGuestPassword(oid, passwordEncoder.encode(newPassword));
            guestResetAt.put(oid, now);

            return ResponseEntity.ok(Map.of("success", true, "message", "수령인 휴대폰으로 임시 비밀번호를 발송했습니다."));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", "문자 발송에 실패했습니다."));
        }
    }

    private boolean samePhone(String left, String right) {
        String a = left == null ? "" : left.replaceAll("[^0-9]", "");
        String b = right == null ? "" : right.replaceAll("[^0-9]", "");
        return !a.isBlank() && a.equals(b);
    }

    // 맞춤액자 보정정보 수정 (입금대기/결제완료/배송준비중만 허용)
    @PostMapping("/update-retouch")
    public ResponseEntity<?> updateRetouch(@RequestBody Map<String, Object> body) {
        try {
            Long itemId = Long.parseLong(body.get("itemId").toString());
            String guestPassword = body.get("guestPassword") == null ? null : body.get("guestPassword").toString();
            String authError = verifyRetouchDecisionAuth(itemId, guestPassword);
            if (authError != null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", authError));
            }

            OrderItemsVo item = orderMapper.selectOrderItemById(itemId);
            if (item == null) {
                return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "주문 상품을 찾을 수 없습니다."));
            }
            String status = item.getOrderStatus();
            if (!"입금대기".equals(status) && !"결제완료".equals(status)) {
                return ResponseEntity.badRequest() 
                    .body(Map.of("success", false, "message", "입금대기, 결제완료, 상태에서만 보정 요청을 수정할 수 있습니다."));
            }

            int retouchEnabled = Integer.parseInt(body.get("retouchEnabled").toString());
            String retouchTypes = body.get("retouchTypes") == null ? null : body.get("retouchTypes").toString();
            String retouchNote = body.get("retouchNote") == null ? null : body.get("retouchNote").toString();

            // enabled=0이면 나버지 null  처리
            if (retouchEnabled == 0) {
                retouchTypes = null;
                retouchNote = null;
            }

            if (retouchEnabled == 1 && (retouchNote == null || retouchNote.isBlank())) {
                return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "요청사항을 입력해주세요."));
            }

            boolean success = orderService.updateRetouchInfo(itemId, retouchEnabled, retouchTypes, retouchNote);

            return ResponseEntity.ok(Map.of("success", success));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError()
                    .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/admin/count-by-status")
    public ResponseEntity<?> countByStatus() {
        try {
            return ResponseEntity.ok(orderService.selectOrderItemCountsByStatus());
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError()
                .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/admin/order-count")
    public ResponseEntity<?> countOrders() {
        try {
            return ResponseEntity.ok(Map.of("count", orderService.countOrders()));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError()
                .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 고객: 승인
    @PostMapping("/retouch/{itemId}/approve")
    public ResponseEntity<?> approveRetouch(
        @PathVariable Long itemId,
        @RequestBody(required = false) Map<String, String> body
    ) {
        String guestPassword = body != null ? body.get("guestPassword") : null;
        String authError = verifyRetouchDecisionAuth(itemId, guestPassword);
        if (authError != null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("success", false, "message", authError));
        }
        orderService.approveRetouch(itemId);
        return ResponseEntity.ok(Map.of("success", true, "itemId", itemId));
    }

    // 고객: 반려
    @PostMapping("/retouch/{itemId}/reject")
    public ResponseEntity<?> rejectRetouch(
        @PathVariable Long itemId,
        @RequestBody Map<String, String> body
    ) {
        String guestPassword = body.get("guestPassword");
        String authError = verifyRetouchDecisionAuth(itemId, guestPassword);
        if (authError != null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("success", false, "message", authError));
        }
        String feedback = body.getOrDefault("feedback", "");
        orderService.rejectRetouch(itemId, feedback);
        return ResponseEntity.ok(Map.of("success", true, "itemId", itemId));
    }

    private String verifyRetouchDecisionAuth(Long itemId, String guestPassword) {
        Long oid = orderMapper.selectOidByItemId(itemId);
        if (oid == null) return "주문 상품을 찾을 수 없습니다.";

        OrderVo order = orderService.selectOrderByOid(oid);
        return verifyOrderViewAuth(order, guestPassword);
    }

    private String verifyOrderViewAuth(OrderVo order, String guestPassword) {
        if (order == null) {
            return "주문을 찾을 수 없습니다.";
        }

        if (isAdminUser()) {
            return null;
        }

        String memberId = resolveLoginMemberId();
        if (memberId != null) {
            return memberId.equals(order.getId()) ? null : "본인 주문만 조회할 수 있습니다.";
        }

        if (order.getGuestPassword() == null || order.getGuestPassword().isBlank()) {
            return "로그인이 필요합니다.";
        }
        if (guestPassword == null || guestPassword.isBlank()) {
            return "비회원 조회 비밀번호가 필요합니다.";
        }
        if (!passwordEncoder.matches(guestPassword, order.getGuestPassword())) {
            return "비밀번호가 일치하지 않습니다.";
        }
        return null;
    }

    private boolean isAdminUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
            || "anonymousUser".equals(authentication.getPrincipal())) {
            return false;
        }
        return authentication.getAuthorities().stream()
            .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private OrderVo sanitizeOrderForResponse(OrderVo order) {
        if (order != null) {
            order.setGuestPassword(null);
        }
        return order;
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
            if (member == null) member = memberService.findWebMemberByEmail(email);
            return member != null ? member.getId() : null;
        }
        return null;
    }

    // 프리뷰 보여주기
    @GetMapping("/order-items/{itemId}/retouch/preview")
    public Map<String, Object> getLatestPreview(@PathVariable Long itemId) {
        OrderItemFileVo latest = orderService.getLatestRetouchPreview(itemId);
        return Map.of(
            "ok", true,
            "itemId", itemId,
            "data", latest
        );
    }

    // 보정 리터치 리스트 (고객)
    @PostMapping("/retouch/list")
    public ResponseEntity<?> myRetouchList(@RequestBody Map<String, String> body) {
        String id = body.get("id");
        return ResponseEntity.ok(Map.of("success", true, "list", orderMapper.selectMyRetouchList(id)));
    }
}