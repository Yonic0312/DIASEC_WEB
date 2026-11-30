import { useState, useEffect, useContext, useRef } from 'react';
import { useNavigate, useLocation } from 'react-router-dom'
import axios from 'axios';
import { MemberContext } from '../../context/MemberContext'
import BankTransfer from './PaymentMethods/BankTransfer'
import requestCardPayment from './PaymentMethods/CardPayment'
import requestKakaoPay from './PaymentMethods/KakaoPay'
import requestRealTimeTransfer from './PaymentMethods/RealTimeTransfer'
import { toast } from 'react-toastify';
import { usePartner } from '../../context/PartnerContext';
import { useSitePromo } from '../../context/SitePromoContext';
import RetouchModal, {
    CUSTOM_FRAME_RETOUCH_OPTION_LABELS,
} from '../Modal/RetouchModal.js';
import { getDiscountedUnitPrice, getEffectiveExtraPercent } from '../../utils/siteDiscount';
import {
    SitePriceRow,
    SitePriceTotal,
    SITE_PRICE_TEXT,
} from '../common/SitePriceDisplay';

const ORDER_FORM_DRAFT_KEY = 'orderFormContactDraft';

function readOrderFormDraft() {
    try {
        const nav = performance.getEntriesByType('navigation')[0];
        const reloadedThisForm =
            nav?.type === 'reload' &&
            typeof nav.name === 'string' &&
            nav.name.includes('/orderForm');

        if (!reloadedThisForm) {
            sessionStorage.removeItem(ORDER_FORM_DRAFT_KEY);
            return null;
        }

        const raw = sessionStorage.getItem(ORDER_FORM_DRAFT_KEY);
        if (!raw) return null;
        const draft = JSON.parse(raw);
        return draft && typeof draft === 'object' ? draft : null;
    } catch {
        return null;
    }
}

const OrderForm = () => {
    const API = process.env.REACT_APP_API_BASE;
    const navigate = useNavigate();
    const location = useLocation();
    const { member, setMember } = useContext(MemberContext);
    const { partnerDiscount, refreshPartner } = usePartner();
    const { refreshSiteDiscount } = useSitePromo();
    const initialItems = location.state?.orderItems || [];
    const [orderItems, setOrderItems] = useState(() => 
        initialItems.map(it => ({
            ...it,
            finishType: it.finishType ?? 'glossy',
            // 보정 기본값 보정 (없으면 0)
            retouchEnabled: it.retouchEnabled ?? 0,
            retouchTypes: it.retouchTypes ?? "",
            retouchNote: it.retouchNote ?? ""
        }))
    );

    console.log("[OrderForm] location.state =", location.state);
    console.log("[OrderForm] location.state.orderItems =", location.state?.orderItems);
    console.log("[OrderForm] initialItems =", initialItems);

    const isGuest = location.state?.isGuest || !member;
    const [guestPwdMatch, setGuestPwdMatch] = useState(null);

    const [reloadDraft] = useState(() => readOrderFormDraft());

    // 비회원 주문조회 비밀번호
    const [guestPassword, setGuestPassword] = useState(reloadDraft?.guestPassword ?? '');
    const [guestPasswordConfirm, setGuestPasswordConfirm] = useState(reloadDraft?.guestPasswordConfirm ?? '');

    const [phone1, setPhone1] = useState(reloadDraft?.phone1 ?? '010');
    const [phone2, setPhone2] = useState(reloadDraft?.phone2 ?? '');
    const [phone3, setPhone3] = useState(reloadDraft?.phone3 ?? '');
    const [ordererName, setOrdererName] = useState(reloadDraft?.ordererName ?? '');
    
    const [emailLocal, setEmailLocal] = useState(reloadDraft?.emailLocal ?? '');
    const [emailDomain, setEmailDomain] = useState(reloadDraft?.emailDomain ?? 'naver.com');
    const [customDomain, setCustomDomain] = useState(reloadDraft?.customDomain ?? '');

    useEffect(() => {
        if (!isGuest) return;

        if (!guestPassword || !guestPasswordConfirm) {
            setGuestPwdMatch(null);
            return;
        }

        setGuestPwdMatch(guestPassword === guestPasswordConfirm);
    }, [isGuest, guestPassword, guestPasswordConfirm]);

    // 기본 로그인 사용자 정보
    const [ordererPhone, setOrdererPhone] = useState('');
    const [credit, setCredit] = useState('');
    const skipSavedRecipientFill = useRef(reloadDraft?.isSameAsOrderer === false);
    const skipSavedAddressFill = useRef(
        Boolean(reloadDraft?.postcode || reloadDraft?.address || reloadDraft?.detailAddress)
    );

    const [paymentMethod, setPaymentMethod] = useState(reloadDraft?.paymentMethod ?? '');

    const [buyerRequest, setBuyerRequest] = useState(reloadDraft?.buyerRequest ?? '');
    const [deliveryMessage, setDeliveryMessage] = useState(reloadDraft?.deliveryMessage ?? '');

    // 배송 수신자 번호
    const [recipientPhone1, setRecipientPhone1] = useState(reloadDraft?.recipientPhone1 ?? '010');
    const [recipientPhone2, setRecipientPhone2] = useState(reloadDraft?.recipientPhone2 ?? '');
    const [recipientPhone3, setRecipientPhone3] = useState(reloadDraft?.recipientPhone3 ?? '');

    useEffect(() => {
        if (member) {
            setOrdererName(member.name || '');
            setOrdererPhone(member.phone || '');

            // 전화번호 분할
            if (member.phone) {
                const cleaned = member.phone.replace(/\s+/g, '-');
                const [p1, p2, p3] = cleaned.split('-');
                setPhone1(p1 || '010');
                setPhone2(p2 || '');
                setPhone3(p3 || '');
            }
        }
    }, [member]);

    useEffect(() => {
        if (member?.email) {
            const [local, domain] = member.email.split('@');
            setEmailLocal(local);

            // 도메인이 셀렉트박스에 없는 값이면 '직접입력'으로 간주
            const domainOptions=["naver.com", "daum.net", "gmail.com", "nate.com", "hanmail.net"];
            if (domainOptions.includes(domain)) {
                setEmailDomain(domain);
            } else {
                setEmailDomain('직접입력');
                setCustomDomain(domain);
            }
        }
    }, [member]);

    const finalEmail = `${emailLocal}@${emailDomain === '직접입력' ? customDomain : emailDomain}`;
    

    // 배송지 목록 및 기본 배송지 불러오기
    const [addressList, setAddressList] = useState([]);
    const [selectedAddress, setSelectedAddress] = useState(null);

    useEffect(() => {
        if (member?.id) {
            axios.get(`${API}/address/${member.id}`)
                .then(res => {
                    setAddressList(res.data);
                    const defaultAddr = res.data.find(addr => addr.isDefault);
                    if (defaultAddr) {
                        setCredit(defaultAddr.credit);
                    }

                    if (skipSavedAddressFill.current) {
                        const kept = reloadDraft?.selectedCno != null
                            ? res.data.find(addr => Number(addr.cno) === Number(reloadDraft.selectedCno))
                            : null;
                        setSelectedAddress(kept || null);
                        if (!kept) skipSavedAddressFill.current = false;
                        return;
                    }

                    if (defaultAddr) {
                        setSelectedAddress(defaultAddr);
                        setPostcode(defaultAddr.postcode || '');
                        setAddress(defaultAddr.address || '');
                        setDetailAddress(defaultAddr.detailAddress || '');
                    }
                })
                .catch(err => console.error("배송지 불러오기 실패", err));
            
            axios.get(`${API}/member/credit`, { params: { id: member.id }})
                .then(res => {
                    setCredit(res.data.credit || 0);
                })
        }
    }, [member]);

    const [recipient, setRecipient] = useState(reloadDraft?.recipient ?? '');
    const [postcode, setPostcode] = useState(reloadDraft?.postcode ?? '');
    const [address, setAddress] = useState(reloadDraft?.address ?? '');
    const [detailAddress, setDetailAddress] = useState(reloadDraft?.detailAddress ?? '');
    const [isSameAsOrderer, setIsSameAsOrderer] = useState(reloadDraft?.isSameAsOrderer ?? true)

    // 크레딧 계산
    const [usedCredit, setUsedCredit] = useState(() => Number(reloadDraft?.usedCredit) || 0);
    const [useFullCredit, setUseFullCredit] = useState(Boolean(reloadDraft?.useFullCredit));
    const FULL_CREDIT_PAYMENT_METHOD = '적립금';

    useEffect(() => {
        if (!selectedAddress) return;

        if (!skipSavedAddressFill.current) {
            setPostcode(selectedAddress.postcode || '');
            setAddress(selectedAddress.address || '');
            setDetailAddress(selectedAddress.detailAddress || '');
        } else {
            skipSavedAddressFill.current = false;
        }
        

        if (isSameAsOrderer) return;

        if (skipSavedRecipientFill.current) {
            skipSavedRecipientFill.current = false;
            return;
        }

        setRecipient(selectedAddress.recipient || '');
        const raw = (selectedAddress.recipientPhone || selectedAddress.phone || '').replace(/\s+/g, '-');
        const [p1, p2, p3] = raw.split('-');
        setRecipientPhone1(p1 || '010');
        setRecipientPhone2(p2 || '');
        setRecipientPhone3(p3 || '');
    }, [selectedAddress, isSameAsOrderer]);

    useEffect(() => {
        const hasNote = deliveryMessage.trim() || buyerRequest.trim();
        const hasCustomRecipient =
            !isSameAsOrderer &&
            (recipient.trim() || recipientPhone2.trim() || recipientPhone3.trim());
        const hasAddress = postcode.trim() || address.trim() || detailAddress.trim();
        const hasPayment = Boolean(paymentMethod) || Number(usedCredit) > 0 || useFullCredit;
        const hasGuestOrderer = !member && (
            ordererName.trim() ||
            phone1 !== '010' ||
            phone2.trim() ||
            phone3.trim() ||
            emailLocal.trim() ||
            customDomain.trim() ||
            guestPassword ||
            guestPasswordConfirm
        );

        if (!hasNote && !hasCustomRecipient && !hasAddress && !hasPayment && !hasGuestOrderer) {
            sessionStorage.removeItem(ORDER_FORM_DRAFT_KEY);
            return;
        }

        sessionStorage.setItem(ORDER_FORM_DRAFT_KEY, JSON.stringify({
            recipient,
            recipientPhone1,
            recipientPhone2,
            recipientPhone3,
            deliveryMessage,
            buyerRequest,
            isSameAsOrderer,
            postcode,
            address,
            detailAddress,
            selectedCno: selectedAddress?.cno ?? null,
            paymentMethod,
            usedCredit,
            useFullCredit,
            ordererName,
            phone1,
            phone2,
            phone3,
            emailLocal,
            emailDomain,
            customDomain,
            guestPassword,
            guestPasswordConfirm,
        }));
    }, [
        recipient,
        recipientPhone1,
        recipientPhone2,
        recipientPhone3,
        deliveryMessage,
        buyerRequest,
        isSameAsOrderer,
        postcode,
        address,
        detailAddress,
        selectedAddress,
        paymentMethod,
        usedCredit,
        useFullCredit,
        ordererName,
        phone1,
        phone2,
        phone3,
        emailLocal,
        emailDomain,
        customDomain,
        guestPassword,
        guestPasswordConfirm,
        member,
    ]);

     useEffect(() => {
        let keepForReload = false;
        const onBeforeUnload = () => {
            keepForReload = true;
        };
        window.addEventListener('beforeunload', onBeforeUnload);
        return () => {
            window.removeEventListener('beforeunload', onBeforeUnload);
            if (!keepForReload) {
                sessionStorage.removeItem(ORDER_FORM_DRAFT_KEY);
            }
        };
     }, []);

    useEffect(() => {
        if (!isSameAsOrderer) return;
        setRecipient(ordererName);
        setRecipientPhone1(phone1);
        setRecipientPhone2(phone2);
        setRecipientPhone3(phone3);
    }, [isSameAsOrderer, ordererName, phone1, phone2, phone3]);

    // OrderForm에서 수정 가능한 주문 아이템 상태로 복사
    const [items, setItems] = useState(() => 
        (orderItems || []).map((it) => ({
            ...it,
            finishType: it.finishType ?? 'glossy',
            // customFrames에서 넘어온 값 정규화
            retouchEnabled: it.retouchEnabled ?? 0,
            retouchTypes: it.retouchTypes ?? null,
            retouchNote: it.retouchNote ?? null,
        }))
    );

    // 총합 계산 ( 최종 결제금액 ) — 할인 적용 시 단가는 반올림 후 × 수량
    const originalSubtotal = items.reduce(
        (sum, item) => sum + Number(item.price) * Number(item.quantity),
        0
    );
    const extraDiscountPercent = getEffectiveExtraPercent(partnerDiscount, originalSubtotal);
    const totalPrice = items.reduce(
        (sum, item) =>
            sum + getDiscountedUnitPrice(item.price, extraDiscountPercent) * Number(item.quantity),
        0
    );
    const deliveryFee = 0; // 배송비
    const CARD_MIN_PAYMENT = 100;
    const payableBeforeCredit = totalPrice + deliveryFee;
    const availableCredit = !isGuest ? Number(credit || 0) : 0;
    // 회원 정보가 아직 없거나 보유 적립금 응답 전에는 한도를 0으로 잡지 않는다.
    const creditReady = Boolean(location.state?.isGuest) || (Boolean(member?.id) && credit !== '');

    const maxUsableCredit = (() => {
        if (!creditReady) return null;
        const cap = Math.min(availableCredit, payableBeforeCredit);
        // 적립금만으로 전액 결제 가능한 경우
        if (cap >= payableBeforeCredit) return cap;
        // 카드 결제 시 PG 최소 결제금액 확보
        if (paymentMethod === '카드결제') {
            return Math.max(0, Math.min(cap, payableBeforeCredit - CARD_MIN_PAYMENT));
        }
        return cap;
    })();

    const finalPrice = Math.max(payableBeforeCredit - usedCredit, 0);
    const cappedCredit = maxUsableCredit == null ? null : Math.min(usedCredit, maxUsableCredit);
    const isCreditOnlyPayment = 
        cappedCredit != null &&
        payableBeforeCredit > 0 && 
        cappedCredit >= payableBeforeCredit;

    // "모두 사용" 체크 시 사용 가능한 최대치로 자동 입력 (결제수단 변경 시에도 재계산)
    useEffect(() => {
        if (maxUsableCredit == null) return;
        if (useFullCredit) setUsedCredit(maxUsableCredit);
    }, [useFullCredit, maxUsableCredit]);

    useEffect(() => {
        if (!maxUsableCredit) return;
        setUsedCredit((prev) => {
            let v = Math.max(0, Math.min(prev, maxUsableCredit));
            if (paymentMethod === '카드결제') {
                const remain = payableBeforeCredit - v;
                if (remain > 0 && remain < CARD_MIN_PAYMENT) {
                    v = Math.max(0, payableBeforeCredit - CARD_MIN_PAYMENT);
                }
            }
            return v;
        });
    }, [maxUsableCredit, paymentMethod, payableBeforeCredit]);

    useEffect(() => {
        if (isCreditOnlyPayment) setPaymentMethod('');
    }, [isCreditOnlyPayment]);

    // 카드결제 시 남는 결제금액이 1~99원이 되지 않도록 적립금 보정
    const normalizeCredit = (value) => {
        if (maxUsableCredit == null) return Math.max(0, value);
        let v = Math.max(0, Math.min(value, maxUsableCredit));
        if (paymentMethod === '카드결제') {
            const remain = payableBeforeCredit - v;
            if (remain > 0 && remain < CARD_MIN_PAYMENT) {
                v = Math.max(0, payableBeforeCredit - CARD_MIN_PAYMENT);
            }
        }
        return v;
    };
    

    const ordererNameRef = useRef(null);
    const phone2Ref = useRef(null);
    const phone3Ref = useRef(null);
    const emailLocalRef = useRef(null);
    const customDomainRef = useRef(null);
    const guestPasswordRef = useRef(null);
    const guestPasswordConfirmRef = useRef(null);
    const recipientRef = useRef(null);
    const postcodeRef = useRef(null);
    const recipientPhone2Ref = useRef(null);
    const recipientPhone3Ref = useRef(null);
    const paymentMethodRef = useRef(null);
    const agreeRef = useRef(null);

    const focusInvalid = (el) => {
        if (!el) return;
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        el.focus({ preventScroll: true });
    };

    // 예시 유효성 검사 (결제 버튼 클릭 시)
    const validateOrder = () => {
        if (!ordererName.trim()) {
            toast.error("주문자 이름을 입력해주세요.");
            focusInvalid(ordererNameRef.current);
            return false;
        }

        if (isGuest) {
            if (!guestPassword || guestPassword.length < 6 || guestPassword.length > 20) {
                toast.error("비회원 주문 비밀번호를 입력해주세요. (6자 이상 ~ 20자 이하)");
                focusInvalid(guestPasswordRef.current);
                return false;
            }

            if (!guestPasswordConfirm) {
                toast.error("비회원 주문 비밀번호 확인을 입력해주세요.");
                focusInvalid(guestPasswordConfirmRef.current);
                return false;
            }

            if (guestPwdMatch === false) {
                toast.error("비회원 주문 비밀번호가 일치하지 않습니다.");
                focusInvalid(guestPasswordConfirmRef.current);
                return false;
            }
        }

        if (!phone2.trim() || !phone3.trim()) {
            toast.error("휴대폰 번호를 입력해주세요.");
            focusInvalid(!phone2.trim() ? phone2Ref.current : phone3Ref.current);
            return false;
        }

        if (!emailLocal.trim() || (emailDomain === '직접입력' && !customDomain.trim())) {
            toast.error("이메일을 정확히 입력해주세요.");
            focusInvalid(!emailLocal.trim() ? emailLocalRef.current : customDomainRef.current);
            return false;
        }

        if (!recipient.trim() || !postcode.trim() || !address.trim()) {
            toast.error("배송지 정보를 모두 입력해주세요.");
            if (!recipient.trim()) focusInvalid(recipientRef.current);
            else focusInvalid(postcodeRef.current);
            return false;
        }

        if (!recipientPhone2.trim() || !recipientPhone3.trim()) {
            toast.error("배송지 휴대폰 번호를 입력해주세요.");
            focusInvalid(!recipientPhone2.trim() ? recipientPhone2Ref.current : recipientPhone3Ref.current);
            return false;
        }

        if (!recipientPhone2.trim() || !recipientPhone3.trim()) {
            toast.error("배송지 휴대폰 번호를 입력해주세요.");
            focusInvalid(!recipientPhone2.trim() ? recipientPhone2Ref.current : recipientPhone3Ref.current);
            return false;
        }

        if (isCreditOnlyPayment) {
            if (!member?.id) {
                toast.error('적립금 전액 결제는 로그인 회원만 가능합니다.');
                return false;
            }
            if (Number(credit || 0) < payableBeforeCredit) {
                toast.error('보유 적립금이 부족합니다.');
                return false;
            }
        } else if (!paymentMethod) {
            toast.error("결제수단을 선택해주세요.");
            focusInvalid(paymentMethodRef.current);
            return false;
        }

        const agreeCheck = agreeRef.current;
        if (!agreeCheck?.checked) {
            toast.error("결제 진행 동의에 체크해주세요.");
            focusInvalid(agreeCheck);
            return false;
        }
        return true;
    }

    // [결제 / 무통장입금]
    const [bankAccount, setBankAccount] = useState('');
    const [depositor, setDepositor] = useState('');

    // 상세주소 검색
    const [scriptLoaded, setScriptLoaded] = useState(false);
    const detailInputRef = useRef(null); // 상세주소로 포커스 이동용

    // Daum 우편번호 스크립트 로딩
    useEffect(() => {
        const script = document.createElement('script');
        script.src = "https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js";
        script.async = true;
        script.onload = () => setScriptLoaded(true);
        document.body.appendChild(script);
        
        return () => {
            document.body.removeChild(script);
        };
    }, []);

    const openPostcodePopup = () => {
        if (!scriptLoaded || !window.daum?.Postcode) {
            toast.error('주소 검색 서비스를 불러오는 중입니다. 잠시 후 다시 시도해 주세요.');
            return;
        }

        new window.daum.Postcode({
            oncomplete: function (data) {
                setPostcode(data.zonecode);
                setAddress(data.roadAddress || data.jibunAddress);

                // ✅ 상세주소 입력창으로 자동 포커스
                setTimeout(() => {
                    detailInputRef.current?.focus();
                }, 100);
            }
        }).open();
    };

    // 주문
    const handleOrder = async () => {
        if (!validateOrder()) return;

        if (isCreditOnlyPayment) {
            await submitOrder({ paymentMethod: FULL_CREDIT_PAYMENT_METHOD });
            return;
        }

        submitOrder();
        return;

        // 카드결제
        if (paymentMethod === '카드결제') {
            requestCardPayment({
                ordererName,
                phone: `${phone1}-${phone2}-${phone3}`,
                email: finalEmail,
                // amount: finalPrice,
                amount: 1,
                onSuccess: async () => {
                    await submitOrder();
                },
                onFail: () => {
                    toast.error('결제가 실패했습니다. 다시 시도해주세요.');
                }
            });
            return;
        }

        // 카카오페이 결제
        if (paymentMethod === '카카오페이') {
            requestKakaoPay({
                ordererName,
                phone: `${phone1}-${phone2}-${phone3}`,
                email: finalEmail,
                amount: finalPrice,
                onSuccess: async () => {
                    await submitOrder();
                },
                onFail: () => {
                    toast.error('결제가 실패했습니다. 다시 시도해주세요.');
                }
            });
            return;
        }

        // 실시간계좌이체(토스) 결제
        if (paymentMethod === '실시간계좌이체') {
            requestRealTimeTransfer({
                ordererName,
                phone: `${phone1}-${phone2}-${phone3}`,
                email: finalEmail,
                amount: finalPrice,
                onSuccess: async () => {
                    await submitOrder();
                },
                onFail: () => {
                    toast.error('결제가 실패했습니다. 다시 시도해주세요.');
                }
            });
            return;
        }
    }

    const submitOrder = async (paymentExtra = {}) => {
        const finalPaymentMethod = paymentExtra.paymentMethod || paymentMethod;
        const finalOrderStatus = finalPaymentMethod === "무통장입금" ? "입금대기" : "결제완료";
        const orderUsedCredit = isCreditOnlyPayment ? payableBeforeCredit : usedCredit;
        const orderFinalPrice = isCreditOnlyPayment ? 0 : finalPrice;

        const orderData = {
            id: member ? member.id : '',
            ordererName,
            ordererPhone: `${phone1}-${phone2}-${phone3}`,
            email:finalEmail,
            recipient,
            postcode,
            address,
            detailAddress,
            usedCredit: orderUsedCredit,
            paymentMethod: finalPaymentMethod,
            depositor,
            bankAccount,
            // receiptType,
            // receiptInfo,
            // receiptMethod,
            totalPrice,
            finalPrice: orderFinalPrice,
            deliveryFee,
            deliveryMessage,
            buyerRequest,
            recipientPhone: `${recipientPhone1}-${recipientPhone2}-${recipientPhone3}`,
            guestPassword: isGuest ? guestPassword : null,
            items: items.map(item => ({
                cid: item.cid,
                pid: item.pid,
                category : item.category,
                title: item.title,
                author: item.author,
                quantity: item.quantity,
                price: getDiscountedUnitPrice(item.price, extraDiscountPercent),
                size: item.size,
                // 맞춤액자는 주문 확정 시 multipart 파일로 업로드 후 서버에서 URL 세팅
                thumbnail: item.category === 'customFrames' ? null : item.thumbnail,
                thumbnailPreview: item.category === 'customFrames' ? null : item.thumbnailPreview,
                orderStatus: finalOrderStatus,
                finishType: item.finishType ?? 'glossy',

                // 보정
                retouchEnabled: item.retouchEnabled ?? 0,
                retouchTypes: item.retouchEnabled ? (item.retouchTypes ?? null) : null,
                retouchNote: item.retouchEnabled ? (item.retouchNote ?? null) : null,
            }))
        };

        try {
            const formData = new FormData();
            formData.append('orderJson', JSON.stringify(orderData));

            items.forEach((item) => {
                if (item.category === 'customFrames' && item.thumbnailFile instanceof File) {
                    formData.append('customFrameFiles', item.thumbnailFile);
                }
                if (item.category === 'customFrames' && item.thumbnailPreviewFile instanceof File) {
                    formData.append('customFramePreviewFiles', item.thumbnailPreviewFile);
                }
            });

            const response = await axios.post(`${API}/order/insert`, formData, {
                headers: { 'Content-Type': 'multipart/form-data' },
                timeout: 600000, // 대용량 맞춤액자 업로드 (최대 10분)
            });
            if (response.data.success) {
                // 장바구니 삭제
                if (!isGuest && member?.id) {
                    await axios.post(`${API}/order/deleteList`, {
                        id: member.id,
                        cidList: orderItems.map(item => item.cid),
                    
                });
            }

                toast.success("주문이 완료되었습니다.");
                navigate('/orderComplete', {
                    state: {
                        oid: response.data.oid,
                        paymentMethod: finalPaymentMethod,
                        finalPrice: orderFinalPrice,
                        address: `${address} ${detailAddress}`,
                        guestPassword: isGuest ? guestPassword : null,

                        // 무통장일 때 보여줄 정보
                        bankTransferInfo: finalPaymentMethod === "무통장입금" ? {
                            bankAccount,
                            depositor,
                            dueText: "주문 후 24시간 이내 입금해 주세요.",
                            // receiptType,
                            // receiptMethod,
                            // receiptInfo,
                        } : null
                    }
                });
            } else {
                toast.error("주문에 실패했습니다. 다시 시도해주세요.");
            }
        } catch (error) {
            console.error("주문 요청 실패:", error);
            const message =
                error.response?.data?.message ||
                "서버 오류로 주문을 처리할 수 없습니다."
            toast.error(message);

            if (String(message).includes("금액이 올바르지 않습니다")) {
                refreshSiteDiscount();
                refreshPartner();
            }
        }
    }

    // 인치 -> cm 변환
    const convertInchToCm = (size) => {
        if (!size) return "";
        if (!size.includes('X')) return size;
        const [inchW, inchH] = size.split(/[xX]/).map(s => s.trim());
        const cmW = Math.round(parseFloat(inchW) * 2.54);
        const cmH = Math.round(parseFloat(inchH) * 2.54);
        return `${Math.round(parseFloat(inchW))} x ${Math.round(parseFloat(inchH))} (${cmW}cm x ${cmH}cm)`;
    }

    const convertCategoryName = (category) => {
        if (category === "masterPiece") {
            return "명화";
        } else if (category === "fengShui") {
            return "풍수그림";
        } else if (category === "authorCollection") {
            return "작가";
        } else if (category === "photoIllustration") {
            return "사진/일러스트";
        } else if (category === "koreanPainting")  {
            return "동양화";
        } else if (category === "customFrames") {
            return "맞춤액자";  
        } 
    }

    // 보정 모달
    const isCustomFrames = (item) => item.category === 'customFrames';

    const retouchOptions = [
        "피부 보정", 
        "얼굴 디테일 보정", 
        "얼굴 라인·몸매 보정", 
        "이미지 역광 및 색감보정", 
        "불필요한 배경 삭제 및 변경",
        "업스케일링 (흐릿한 사진 선명보정)",
    ];

    // 보정 요청 모달 상태
    const [retouchTargetIndex, setRetouchTargetIndex] = useState(null);
    const [retouchModalOpen, setRetouchModalOpen] = useState(false);
    const [editingIndex, setEditingIndex] = useState(null);

    const [retouchDraft, setRetouchDraft] = useState({
        enabled: true,
        types: [],
        note: '',
    });

    const openRetouchModal = (idx) => {
        const target = items[idx];

        const enabled = (target.retouchEnabled ?? 0) === 1;

        const labelSet = new Set(CUSTOM_FRAME_RETOUCH_OPTION_LABELS);
        const typesArr = (
            target.retouchTypes && typeof target.retouchTypes === 'string'
                ? target.retouchTypes.split(',').map((s) => s.trim()).filter(Boolean)
                : Array.isArray(target.retouchTypes)
                    ? target.retouchTypes
                    : []
        ).filter((t) => labelSet.has(t));

        setRetouchTargetIndex(idx);
        setRetouchDraft({
            enabled: true,
            types: enabled ? typesArr : [],
            note: enabled ? (target.retouchNote ?? '') : '',
        });
        setRetouchModalOpen(true);
    };

    const cancelRetouchFromModal = () => {
        if (retouchTargetIndex === null) return;

        const target = items[retouchTargetIndex];
        const hasRetouch =
            Number(target?.retouchEnabled ?? 0) === 1 ||
            (target?.retouchTypes ?? '').toString().trim().length > 0 ||
            (target?.retouchNote ?? '').toString().trim().length > 0;
        
        // 저장된 보정 내용이 없으면 그냥 닫기
        if (!hasRetouch) {
            closeRetouchModal();
            return;
        }
        setItems((prev) =>
            prev.map((it, idx) => {
                if (idx !== retouchTargetIndex) return it;
                return {
                    ...it,
                    retouchEnabled: 0,
                    retouchTypes: null,
                    retouchNote: null,
                };
            })
        );
        setRetouchModalOpen(false);
        setRetouchTargetIndex(null);
        toast.success('보정 요청이 취소되었습니다.');
    };

    const closeRetouchModal = () => {
        setRetouchModalOpen(false);
        setRetouchTargetIndex(null);
    };

    const saveRetouch = () => {
        if (retouchTargetIndex === null) return;

        if (retouchDraft.types.length === 0) {
            toast.warn('보정 항목을 하나 이상 선택해주세요.');
            return;
        }

        setItems((prev) =>
            prev.map((it, idx) => {
                if (idx !== retouchTargetIndex) return it;

                const enabledVal = 1;
                const typesStr = retouchDraft.types.join(', ');
                const noteStr = retouchDraft.note ?? '';

                return {
                    ...it,
                    retouchEnabled: enabledVal,
                    retouchTypes: typesStr,
                    retouchNote: noteStr,
                };
            })
        );

        setRetouchModalOpen(false);
        setRetouchTargetIndex(null);
        toast.success("요청사항이 접수되었습니다. 보정 완료 시 문자로 안내해 드리겠습니다.");
    };

    return (
        <div className="flex flex-col w-full items-center mt-20">
            <div 
                className="
                    flex 
                    text-[20px] md:text-[24px]
                    font-bold pb-2 justify-center mb-5">주문/결제</div>

            <div className="
                w-full font-bold mb-2
                text-[16px] md:text-[18px]"
            >
                <span className="ml-2">주문상품</span>
                <hr />
            </div>

            {/* <div className="
                flex flex-row w-full text-center px-5 mt-4 font-medium 
                text-[13px] md:text-base">
                <div className="w-[60%]"><span>상품정보</span></div>
                <div className="w-[15%]"><span>수량</span></div>
                <div className="w-[25%]"><span>주문금액</span></div>
            </div> */}
            
            {/* 물건 */}
            <div className="flex flex-col gap-2 w-full max-h-[200px] md:max-h-[300px] overflow-y-scroll">
                {items.map((item, index) => (
                    <div
                        key={index}
                        className="
                            flex flex-row w-full h-full border-b border-gray-200
                            px-2 md:px-5 
                            py-2">
                        <div className="
                            flex w-[58%] h-fit
                            gap-[6px] md:gap-3"
                        >
                            <img src={item.thumbnailPreview || item.thumbnail}
                                className="
                                    shrink-0
                                    md:w-[100px] w-[clamp(70px,13.03vw,100px)]
                                    md:h-[100px] h-[clamp(70px,13.03vw,100px)]" alt={item.title} />
                            <div 
                                className="
                                    flex flex-col justify-between
                                    text-[13px] md:text-base
                                ">
                                <div className="flex flex-col">
                                    <span className="
                                        font-semibold line-clamp-1">{item.title}
                                    </span>
                                    <span className="text-gray-500 text-[12px]">
                                        {item.author}
                                    </span>
                                </div>
                            
                                <div 
                                    className="
                                        flex flex-col items-start
                                        text-[12px] md:text-[14px]"
                                >
                                    {/* <span className="
                                        font-semibold 
                                        md:text-sm text-[clamp(10px,1.8252vw,14px)]">
                                            {item.price.toLocaleString()}원
                                    </span> */}

                                    <span className="text-gray-500">
                                        {convertCategoryName(item.category)} / {item.finishType === 'matte' ? '무광' : '유광'}
                                    </span>
                                    <span className="text-gray-500">
                                        사이즈 : {convertInchToCm(item.size)}
                                    </span>
                                </div>
                            </div>
                        </div>

                        <div className="
                            flex justify-end items-end w-[12%]
                            md:text-xl text-[clamp(14px,2.607vw,20px)]"
                        >
                            <span className="font-medium">
                                {item.quantity}개
                            </span>
                        </div>

                        <div className="flex justify-end items-end w-[30%] text-end flex-1">
                            <div className="flex flex-col justify-between h-full">
                                {/* 보정 확인 수정 버튼 */}
                                {isCustomFrames(item) && (
                                    <div className='w-full h-full'>
                                        <div className={`
                                                top-0 text-[12px] 
                                                ${Number(item.retouchEnabled) === 1 ? 'text-black' : 'text-gray-500'} `}
                                        >
                                            {/* <span className="font-semibold">보정:</span>{" "} */}
                                            <button
                                                type="button"
                                                onClick={() => openRetouchModal(index)}
                                                className='ml-1 px-2 py-1 rounded border text-[clamp(10px,1.56vw,12px)] hover:bg-gray-50'
                                            >
                                                {Number(item.retouchEnabled) === 1 ?  '보정 수정' : '보정 요청'}
                                            </button>
                                        </div>
                                    </div>
                                )}

                                <SitePriceRow
                                    unitPrice={item.price}
                                    quantity={Number(item.quantity)}
                                    originalOrderTotal={originalSubtotal}
                                    neutralClassName={`${SITE_PRICE_TEXT} font-bold`}
                                />
                            </div>
                        </div>
                    </div>
                ))}
            </div>
            {/* 물건 */}
            <hr/>

            <div className="
                w-full mt-10 font-bold 
                text-[16px] md:text-[18px]"
            >
                <span className="ml-2">주문자 정보</span>
            </div>

            <div className="
                w-full mx-auto mb-10
                md:text-base text-[clamp(11px,2.085vw,16px)]
            ">
                <hr/>
                <div className="
                    flex md:flex-row flex-col md:items-center items-start
                    mt-3 mx-3 mb-3">
                    <div className="w-[150px] 
                        text-[13px] md:text-base"
                    >
                        주문자 이름
                    </div>
                    <input 
                        type="text" 
                        ref={ordererNameRef}
                        value={ordererName} 
                        onChange={(e) => setOrdererName(e.target.value)}
                        className="
                        text-[13px] md:text-base
                        md:w-[200px] w-full border-[1px] h-8 px-2"
                    />
                </div>

                <hr/>

                <div className="
                    flex md:flex-row flex-col md:items-center items-start 
                    mt-3 mx-3 mb-3">
                    <div className="w-[150px] 
                        text-[13px] md:text-base">
                        주문자 연락처
                    </div>
                    <div className="md:w-auto w-full flex gap-1">
                        <select className="
                            text-[13px] md:text-base
                            md:w-[100px] w-1/3 gap-1 h-8 border border-gray-300" 
                            value={phone1} 
                            onChange={(e) => setPhone1(e.target.value)}
                        >
                            <option value="010">010</option>
                            <option value="011">011</option>
                            <option value="016">016</option>
                            <option value="017">017</option>
                            <option value="018">018</option>
                            <option value="019">019</option>
                        </select>
                        <input 
                            type="text" 
                            ref={phone2Ref}
                            value={phone2} 
                            onChange={(e) => setPhone2(e.target.value)}
                            maxLength="4" 
                            inputMode="numeric" 
                            className="
                                text-[13px] md:text-base
                                md:w-[100px] w-1/3 h-8 border border-gray-300 pl-2"
                        />
                        <input 
                            type="text" 
                            ref={phone3Ref}
                            value={phone3} 
                            onChange={(e) => setPhone3(e.target.value)} 
                            maxLength="4" 
                            inputMode="numeric" 
                            className="
                                text-[13px] md:text-base
                                md:w-[100px] w-1/3 h-8 border border-gray-300 pl-2"
                        />
                    </div>
                </div>

                <hr/>

                <div className="flex md:flex-row flex-col items-start mt-3 ml-3 mb-3">
                    <div className="
                        w-[150px] 
                        text-[13px] md:text-base"
                    >
                        이메일
                    </div>
                        <div className="
                            flex flex-col 
                            text-[13px] md:text-base"
                        >
                            <div className="flex flex-row items-end">
                                <input 
                                    type="text" 
                                    ref={emailLocalRef}
                                    value={emailLocal} 
                                    onChange={(e) => setEmailLocal(e.target.value)}
                                    className="
                                        text-[13px] md:text-base
                                        md:w-[200px] w-1/2 border-[1px] h-8 pl-2" 
                                />
                                <span className="text-[15px] md:mx-2 mx-1">@</span>
                                {emailDomain === '직접입력' ? (
                                    <input type="text" ref={customDomainRef} value={customDomain} onChange={(e) => setCustomDomain(e.target.value)} className="md:w-[200px] w-1/2 border-[1px] h-8 pl-2" 
                                    />
                                ) : (
                                    <input type="hidden" value={emailDomain} readOnly className="md:w-[200px] w-1/2 border-[1px] h-8 pl-2" />
                                )}

                                <select className="md:w-[200px] w-1/2 border-[1px] h-8" value={emailDomain} onChange={(e) => setEmailDomain(e.target.value)}>
                                    <option value="naver.com">naver.com</option>
                                    <option value="daum.net">daum.net</option>
                                    <option value="gmail.com">gmail.com</option>
                                    <option value="nate.com">nate.com</option>
                                    <option value="hanmail.net">hanmail.net</option>
                                    <option value="직접입력">직접입력</option>
                                </select>    
                            </div>
                    </div>
                </div>

                {isGuest && ( 
                    <>
                        <hr/>
                        <div className="flex md:flex-row flex-col items-start mt-3 ml-3 mb-3">
                            <div className="w-[150px]">
                                <span className="text-[13px] md:text-base">
                                    주문조회 비밀번호
                                </span>
                            </div>
                            <div className="flex flex-col">
                                <input
                                    type="password"
                                    ref={guestPasswordRef}
                                    value={guestPassword}
                                    onChange={(e) => setGuestPassword(e.target.value)}
                                    className="
                                        text-[13px] md:text-base    
                                        md:w-[200px] w-full border-[1px] h-8 px-2"
                                />
                                <span className="
                                    mt-1
                                    md:text-xs text-[11px]">
                                    (6자 이상 20자 이하)
                                </span>
                            </div>
                        </div>

                        <hr/>
                        <div className="flex md:flex-row flex-col items-start mt-3 ml-3 mb-3 ">
                            <div className="
                                w-[150px] 
                                text-[13px] md:text-base"
                            >
                                비밀번호 확인
                            </div>
                            <div className="flex flex-col">
                                <input
                                    type="password"
                                    ref={guestPasswordConfirmRef}
                                    value={guestPasswordConfirm}
                                    onChange={(e) => setGuestPasswordConfirm(e.target.value)}
                                    className="
                                        text-[13px] md:text-base
                                        md:w-[200px] border-[1px] h-8 px-2"
                                />

                                {/* 실시간 일치 여부 표시 */}
                                {guestPwdMatch === false && (
                                    <span className="text-[11px] text-red-500 mt-1">비밀번호가 일치하지 않습니다.</span>
                                )}
                                {guestPwdMatch === true && (
                                    <span className="text-[11px] text-green-600 mt-1">비밀번호가 일치합니다.</span>
                                )}
                            </div>
                        </div>
                    </>    
                )}


                {/* 물건이 커스텀일 경우 (구분을 pid가 -1, -2인걸로 구분함)
                {items.some(item => item.category === 'wall' || item.category === 'table') && (
                    <div className="flex flex-row items-center mt-3 ml-3 mb-3">
                        <div className="w-[150px] text-sm">
                            이미지
                        </div>
                        <span className="text-xs ml-1">
                            결제 후 
                            <span className="text-sm font-semibold text-blue-700"> d2one@naver.com</span>
                            으로 이미지 파일을 보내주세요 (<span className="underline px-1 text-yellow-700">탁상용, 벽걸이 액자 주문시</span>)
                        </span>
                    </div>
                )} */}
                <hr/>
            </div>
            <hr/>

            <div className="
                w-full mt-10 font-bold 
                text-[16px] md:text-[18px]">
                <span className="ml-2">배송 정보</span>
            </div>

            <div className="w-full mx-auto mb-10">
                <hr/>
                {member ? (
                <div className="
                    flex md:flex-row flex-col md:items-center items-start 
                    mt-3 mx-3 mb-3">
                    <div className="w-[150px]">
                        <label className="md:text-base text-[clamp(11px,2.085vw,16px)]">내 배송지</label>
                    </div>
                    <select className="md:w-[600px] w-full px-2 border-[1px] h-8 mt-1 text-[13px]"
                        onChange={(e) => {
                            const selected = addressList.find(addr => addr.cno === Number(e.target.value));
                            setIsSameAsOrderer(false);
                            setSelectedAddress(selected);
                        }}
                        value={selectedAddress?.cno ?? (addressList.find(a => a.is_default)?.cno || '')}>
                        {addressList.length === 0 && (
                            <option value="" disabled hidden>- 저장된 배송지를 선택하세요</option>
                        )}
                        {addressList.length > 0 &&
                            addressList.map(addr => (
                                <option key={addr.cno} value={addr.cno}>
                                    [{addr.label}] {addr.recipient} / {addr.address} {addr.detailAddress}
                                </option>
                        ))}
                        {addressList.length === 0 && (
                            <option value="">리스트가 없습니다</option>
                        )}
                    </select>
                </div>
                ) : (
                    <div></div>
                )}

                <hr/>
                <div className="
                    flex md:flex-row flex-col md:items-center items-start 
                    text-[13px] md:text-base
                    mt-3 mx-3 mb-3">
                    <div className="
                        w-[150px]
                        flex md:flex-col flex-row md:items-start items-center md:gap-1 gap-2
                        text-[13px] md:text-base"
                    >
                        <span>받는 사람</span>
                        <label className="inline-flex items-center gap-1 cursor-pointer select-none text-[12px] text-gray-600 font-normal">
                            <input
                                type="checkbox"
                                checked={isSameAsOrderer}
                                onChange={(e) => {
                                    setIsSameAsOrderer(e.target.checked);
                                    if (e.target.checked) {
                                        setSelectedAddress(null);
                                    }
                                }}
                            />
                            <span>주문자와 동일</span>
                        </label>
                    </div>
                    <input type="text" ref={recipientRef} value={recipient} onChange={(e) => setRecipient(e.target.value)}
                        disabled={isSameAsOrderer}
                        className="md:w-[200px] w-full border-[1px] h-8 px-2" />
                </div>

                <hr/>

                <div className="
                    flex md:flex-row flex-col md:items-center items-start
                    text-[13px] md:text-base
                    mt-3 ml-3 mb-3">
                    <div className="w-[150px]"
                    >
                        주소
                    </div>
                    <div className="
                        md:w-auto w-full flex flex-col gap-2 pr-2">
                        <div className="flex">
                            <input type="text" ref={postcodeRef} value={postcode} readOnly placeholder="우편번호" 
                                className="md:w-[200px] w-1/2 border-[1px] h-8 pl-2" />
                            <button className="
                                h-8 bg-black text-white rounded border-opacity-15 
                                md:px-4 px-2 md:ml-3 ml-1" 
                                onClick={openPostcodePopup}
                            >
                                주소검색
                            </button>
                        </div>
                        <input type="text" value={address} readOnly placeholder="기본주소" className="border-[1px] md:w-[400px] w-full h-8 px-2" />
                        <input type="text" value={detailAddress} onChange={(e) => setDetailAddress(e.target.value)} placeholder="나머지 주소(선택 입력 가능)" className="border-[1px] h-8 px-2" />
                    </div>
                </div>

                <hr/>

                <div className="
                    text-[13px] md:text-base
                    flex md:flex-row flex-col md:items-center items-start 
                    mt-3 ml-3 mb-3">
                    <div className="w-[150px]"
                    >
                        휴대전화
                    </div>
                    <div className="
                        flex md:w-auto w-full gap-1">
                        <select 
                            className=" w-[100px] h-8 border border-gray-300 pl-2"
                            value={recipientPhone1}    
                            onChange={(e) => setRecipientPhone1(e.target.value)}
                            disabled={isSameAsOrderer}
                        >
                                <option>010</option>
                                <option>011</option>
                                <option>016</option>
                                <option>017</option>
                                <option>018</option>
                                <option>019</option>
                        </select>
                        <input 
                            ref={recipientPhone2Ref}
                            type="text" 
                            value={recipientPhone2}
                            onChange={(e) => setRecipientPhone2(e.target.value)}
                            disabled={isSameAsOrderer}
                            maxLength="4" 
                            inputMode="numeric" 
                            className="w-[100px] h-8 border border-gray-300 pl-2"
                        />
                        <input 
                            ref={recipientPhone3Ref}
                            type="text" 
                            value={recipientPhone3}
                            onChange={(e) => setRecipientPhone3(e.target.value)}
                            disabled={isSameAsOrderer}
                            maxLength="4" 
                            inputMode="numeric" 
                            className="w-[100px] h-8 border border-gray-300 pl-2"/>
                    </div>
                </div>

                <hr/>

                <div className="
                    flex md:flex-row flex-col md:items-center items-start 
                    text-[13px] md:text-base
                    mt-3 mx-3 mb-3">
                    <div className="
                        min-w-[150px]
                        text-[13px] md:text-base"
                    >
                        배송 메세지
                    </div>
                    <input 
                        type="text" 
                        className="w-full border-[1px] h-8 px-2" 
                        value={deliveryMessage}
                        onChange={(e) => setDeliveryMessage(e.target.value)}
                    />
                </div>
                <hr/>

                <div className="
                    flex md:flex-row flex-col md:items-center items-start 
                    text-[13px] md:text-base
                    mt-3 mx-3 mb-3">
                    <div className="min-w-[150px]"
                    >
                        구매자 요청사항
                    </div>
                    <input 
                        type="text" 
                        className="w-full border-[1px] h-8 px-2" 
                        value={buyerRequest}
                        onChange={(e) => setBuyerRequest(e.target.value)}
                        // placeholder="(뒷면 와이어 설치, 뒷면 프레임 없이 제작, 대량주문 등)"
                    />
                </div>
                <hr/>
            </div>
            <hr/>
            
            {!isGuest && (
                <>
                    <div className="
                        w-full mt-10 font-bold
                        text-[16px] md:text-[18px]">
                        <span className="ml-2">할인 / 부가결제 </span>
                    </div>

                    <div className="w-full mx-auto mb-10">
                        <hr/>
                        <div className="
                            flex md:flex-row flex-col md:items-center items-start
                            text-[13px] md:text-base
                            mt-3 ml-3 mb-3">
                            <div className="w-[150px]">
                                적립금
                            </div>
                            <div>
                                <div className="flex flex-row items-center flex-wrap gap-2">
                                    <input
                                        type="text"
                                        inputMode="numeric"
                                        className="w-full md:w-[120px] border-[1px] h-8 pl-2 mr-1"
                                        value={usedCredit}
                                        disabled={useFullCredit}
                                        onChange={(e) => {
                                            const input = Number(String(e.target.value).replace(/\D/g, '') || 0);
                                            const next = normalizeCredit(input);

                                            if (next !== input) {
                                                if (input > availableCredit) {
                                                    toast.error("보유 적립금보다 많이 입력할 수 없습니다.");
                                                } else if (input > payableBeforeCredit) {
                                                    toast.error("결제금액보다 많이 사용할 수 없습니다.");
                                                } else if (paymentMethod === '카드결제') {
                                                    toast.info(`카드·간편결제는 최종 결제금액이 ${CARD_MIN_PAYMENT}원 이상이어야 합니다. 적립금을 ${next.toLocaleString()}원으로 조정했습니다.`);
                                                }
                                            }
                                            setUsedCredit(next);
                                    }}/>
                                    <span>원</span>
                                    <label className="flex items-center gap-1 text-sm cursor-pointer select-none">
                                        <input
                                            type="checkbox"
                                            checked={useFullCredit}
                                            disabled={availableCredit <= 0}
                                            onChange={(e) => {
                                                const checked = e.target.checked;
                                                setUseFullCredit(checked);
                                                if (!checked) setUsedCredit(0);
                                            }}
                                        />
                                        모두 사용
                                    </label>
                                </div>
                                {isCreditOnlyPayment && (
                                    <p className="mt-1 text-[12px] md:text-[13px] text-[#a57647]">
                                        적립금으로 전액 결제됩니다. 별도 결제 없이 주문이 완료됩니다.
                                    </p>
                                )}
                                {useFullCredit && !isCreditOnlyPayment && usedCredit > 0 && (
                                    <p className="mt-1 text-[12px] md:text-[13px] text-[#a57647]">
                                        적립금 {usedCredit.toLocaleString()}원 사용 후, 남은 {finalPrice.toLocaleString()}원은 아래 결제수단으로 결제됩니다.
                                    </p>
                                )}
                                {paymentMethod === '카드결제' && (
                                    <p className="mt-1 text-[12px] md:text-[13px] text-gray-500">
                                        카드·간편결제 시 최종 결제금액은 {CARD_MIN_PAYMENT}원 이상이어야 합니다. (적립금 자동 조정)
                                    </p>
                                )}
                                <span className="
                                    text-[12px] md:text-[14px]
                                    text-right text-gray-500"
                                > (보유 : {Number(credit || 0).toLocaleString()}원)</span>
                            </div>
                        </div>
                        
                        <hr/>
                    </div>
                </>
            )}
            {!isCreditOnlyPayment && (
            <>
            <div 
                className="
                    w-full mt-10 font-bold pl-2
                    text-[16px] md:text-[18px]">
                <span>결제수단</span>
            </div>

            <div className="w-full mb-10">
                <hr/>
                <div className="
                    flex flex-row h-[50px] items-center mt-3 mb-3 mx-3
                    text-[13px] md:text-base">
                    {/* {["무통장입금", "카드결제", "카카오페이", "실시간계좌이체"].map((method) => ( */}
                    {["무통장입금", "카드결제"].map((method) => (
                    <button
                        key={method}
                        ref={method === '무통장입금' ? paymentMethodRef : undefined}
                        onClick={() => setPaymentMethod(method)}
                        className={`w-[50%] h-full border-[1px] ${paymentMethod === method ? 'bg-black text-white' : 'bg-white text-black'}`}>
                        {method}
                    </button>
                    ))}
                </div>

                {/* 💡 이 아래 부분에 각각 컴포넌트를 조건부로 렌더링합니다 */}
                {paymentMethod === "무통장입금" && (
                    <BankTransfer 
                        bankAccount={bankAccount} setBankAccount={setBankAccount}
                        depositor={depositor} setDepositor={setDepositor}
                        // receiptType={receiptType} setReceiptType={setReceiptType}
                        // receiptMethod={receiptMethod} setReceiptMethod={setReceiptMethod}
                        // receiptInfo= {receiptInfo} setReceiptInfo={setReceiptInfo} // 휴대폰번호 or 사업자 번호
                    />
                )}

                {/* {paymentMethod === "카드결제" && (
                    <div className="
                        flex flex-col p-2 gap-2
                        md:text-sm text-[clamp(11px,1.8252vw,14px)]">
                        <span className="flex">- 소액 결제의 경우 PG사 정책에 따라 결제 금액 제한이 있을 수 있습니다.</span>
                        <span className="flex">- 카드사 제휴혜택은 제공되지 않습니다</span>
                    </div>
                )} */}

                {paymentMethod === "카카오페이" && (
                    <div className="
                        flex flex-col p-2 gap-2
                        md:text-sm text-[clamp(11px,1.8252vw,14px)]">
                        <span className="flex">- 카카오페이는 카카오톡에서 카드 등록 후 간단하게 비밀번호만으로 결제할 수 있는 빠르고 편리한 모바일 결제 서비스입니다.</span>
                        <span className="flex">- 카카오머니로 결제 시, 현금영수증 발급은 ㈜카카오페이에서 발급가능합니다.</span>
                        <span className="flex">- 카카오페이 간편결제 혜택 및 할부 적용 여부는 해당 카드사 정책에 따라 변경될 수 있습니다.</span>
                        <span className="flex">- 자세한 내용은 카카오페이에서 제공하는 카드사별 정책을 확인해주세요.</span>
                    </div>
                )}
            </div>
            </>
            )}
            
            <div className="
                w-full mt-10 pl-2 font-bold
                text-[16px] md:text-[18px]">
                <span>결제금액 </span>
            </div>

            <div className="
                w-full mx-auto mb-10
                text-[13px] md:text-base">
                <hr/>
                <div className="flex flex-row items-center justify-between mt-3 mx-3 mb-3">
                    <div className="w-[150px]">
                        주문 금액
                    </div>
                    <span>
                        {' '}
                        <SitePriceTotal
                            original={originalSubtotal}
                            discounted={totalPrice}
                            originalOrderTotal={originalSubtotal}
                            className={SITE_PRICE_TEXT}
                        />
                        {' '}
                    </span>
                </div>
                <hr />
                
                <div className="flex flex-row items-center justify-between mt-3 mx-3 mb-3">
                    <div className="w-[150px]">
                        배송비
                    </div>
                    {/* <span> {deliveryFee.toLocaleString()} 원</span> */}
                    <span className="text-green-600">무료배송</span>
                </div>
                <hr />
                <div className="flex flex-row items-center justify-between mt-3 mx-3 mb-3">
                    <div className="w-[150px]">
                        할인
                    </div>
                    <span> {usedCredit.toLocaleString()}원</span>
                </div>
                <hr />
                <div className="flex flex-row items-center justify-between mt-3 mx-3 mb-3 font-semibold">
                    <div className="w-[150px]">
                        최종 결제 금액
                    </div>
                    <span> {finalPrice.toLocaleString()}원</span>
                </div>
                <hr/>

                <div className='flex items-center ml-3 mt-4'>
                    <input type="checkbox" id="agree" ref={agreeRef} className="w-4 h-4 mr-2" />
                    <label htmlFor="agree">
                        결제 정보를 확인하였으며, 구매 진행에 동의합니다.
                    </label>
                </div>

                <div className='w-full h-[50px] px-3 mt-5'
                    onClick={handleOrder}>
                    <button className="w-full h-[50px] bg-black text-white ">
                        <span className='font-semibold'>
                            {isCreditOnlyPayment ? '적립금 전액 결제' : `${finalPrice.toLocaleString()}원 결제하기`}
                        </span>
                    </button>
                </div>
            </div>
            <RetouchModal
                open={retouchModalOpen}
                onClose={closeRetouchModal}
                draft={retouchDraft}
                setDraft={setRetouchDraft}
                onSave={saveRetouch}
                secondaryFooter={{
                    label: '보정 취소',
                    onClick: cancelRetouchFromModal,
                }}
            />
        </div>
    )
}

export default OrderForm