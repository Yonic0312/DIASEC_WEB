package com.diasec.diasec_backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.diasec.diasec_backend.security.CustomUserDetails;
import com.diasec.diasec_backend.service.CartService;
import com.diasec.diasec_backend.service.MemberService;
import com.diasec.diasec_backend.vo.CartVo;
import com.diasec.diasec_backend.vo.MemberVo;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/cart")
public class CartController {

    private final CartService cartService;
    private final MemberService memberService;

    @PostMapping("/insert")
    public ResponseEntity<?> insertCartItems(@RequestBody List<CartVo> cartList) {
        cartService.insertCartItems(cartList);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/list")
    public ResponseEntity<?> getCart() {
        String loginId = resolveLoginMemberId();
        if (loginId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("로그인이 필요합니다.");
        }
        return ResponseEntity.ok(cartService.getCartByUserId(loginId));
    }
    
    @PutMapping("/update")
    public ResponseEntity<?> updateQuantity(@RequestBody CartVo cartVo) {
        String loginId = resolveLoginMemberId();
        if (loginId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("로그인이 필요합니다.");
        }
        cartVo.setId(loginId);
        if (cartService.updateQuantity(cartVo) == 0) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("본인 장바구니만 수정할 수 있습니다.");
        }
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> deleteCartItem(@RequestParam int cid) {
        String loginId = resolveLoginMemberId();
        if (loginId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("로그인이 필요합니다.");
        }
        if (cartService.deleteItemByCid(cid, loginId) == 0) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("본인 장바구니만 삭제할 수 있습니다.");
        }
        return ResponseEntity.ok("삭제 완료");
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
}
