import React, { useEffect, useState } from 'react';
import { toast } from 'react-toastify';
import axios from 'axios';

const MAX_REVIEW_IMAGES = 5;

const Admin_ReviewManager = () => {
    const API = process.env.REACT_APP_API_BASE;
    const [reviews, setReviews] = useState([]);
    const [searchKeyword, setSearchKeyword] = useState('');
    const [selectedRating, setSelectedRating] = useState('');
    const [showHiddenOnly, setShowHiddenOnly] = useState(false);
    const [startDate, setStartDate] = useState('');
    const [endDate, setEndDate] = useState('');
    const [currentPage, setCurrentPage] = useState(1);
    const itemsPerPage = 4;

    useEffect(() => {
        axios.get(`${API}/review/admin/all`, { withCredentials: true })
            .then(res => setReviews((res.data || []).map(normalizeReview)))
            .catch(err => console.error('리뷰 불러오기 실패', err));
    }, [API]);

    const filteredReviews = reviews.filter(review => {
        const keywordMatch = 
            (review.id || '').includes(searchKeyword) ||
            (review.title || '').includes(searchKeyword) ||
            (review.content || '').includes(searchKeyword)

        const dateMatch = 
            (!startDate || review.createdAt >= startDate) && 
            (!endDate || review.createdAt <= endDate);

        const ratingMatch = selectedRating
            ? Number(review.rating) === Number(selectedRating)
            : true;

        const hiddenMatch = showHiddenOnly ? !!review.hidden : true;
        return keywordMatch && dateMatch && ratingMatch && hiddenMatch;
    });

    // 삭제
    const handleDelete = async (rid) => {
        if (window.confirm('정말 삭제하시겠습니까?')) {
            try {
                await axios.delete(`${API}/review/delete/${rid}`, { withCredentials: true });
                toast.success('삭제되었습니다.');
                setReviews(prev => prev.filter(f => f.rid !== rid));
            } catch (err) {
                console.error('삭제 실패', err);
                toast.error('삭제에 실패했습니다.');
            }
        }
    };

    const normalizeReview = (review) => ({
        ...review,
        images: (review.images || []).filter(Boolean),
    });

    const handleDeleteImage = async (rid, url) => {
        if (!window.confirm('이 이미지를 삭제하시겠습니까?')) return;
        try {
            await axios.post(
                `${API}/review/admin/image/delete`,
                { rid, imageUrl: url },
                { withCredentials: true }
            );
            setReviews((prev) =>
                prev.map((r) =>
                    r.rid === rid
                        ? { ...r, images: (r.images || []).filter((image) => image !== url) }
                        : r
                )
            );
            toast.success('이미지를 삭제했습니다.');
        } catch (err) {
            console.error('이미지 삭제 실패', err);
            toast.error(err.response?.data?.message || '이미지 삭제에 실패했습니다.');
        }
    };

    const handleAddImages = async (rid, fileList, currentCount) => {
        const files = Array.from(fileList || []);
        if (files.length === 0) return;
        if (currentCount + files.length > MAX_REVIEW_IMAGES) {
            toast.error(`이미지는 최대 ${MAX_REVIEW_IMAGES}장까지 등록할 수 있습니다.`);
            return;
        }

        const formData = new FormData();
        formData.append('rid', rid);
        files.forEach((file) => formData.append('images', file));

        try {
            const res = await axios.post(`${API}/review/admin/image`, formData, {
                withCredentials: true,
            });
            const added = res.data?.images || [];
            setReviews((prev) =>
                prev.map((r) =>
                    r.rid === rid ? { ...r, images: [...(r.images || []), ...added] } : r
                )
            );
            toast.success('이미지를 추가했습니다.');
        } catch (err) {
            console.error('이미지 추가 실패', err);
            toast.error(err.response?.data?.message || '이미지 추가에 실패했습니다.');
        }
    };

    const handleToggleHidden = async (review) => {
        const nextHidden = !review.hidden;
        try {
            await axios.post(
                `${API}/review/hide/${review.rid}`,
                { hidden: nextHidden },
                { withCredentials: true }
            );
            setReviews((prev) =>
                prev.map((r) => (r.rid === review.rid ? { ...r, hidden: nextHidden } : r))
            );
            toast.success(nextHidden ? '후기를 숨겼습니다.' : '후기를 다시 표시합니다.');
        } catch (err) {
            console.error('숨김 처리 실패', err);
            toast.error('숨김 처리에 실패했습니다.');
        }
    };

    // 페이징
    const totalPages = Math.max(1, Math.ceil(filteredReviews.length / itemsPerPage));
    const currentItems = filteredReviews.slice((currentPage - 1) * itemsPerPage, currentPage * itemsPerPage);

    const pageGroupSize = 10;
    const currentGroup = Math.floor((currentPage - 1) / pageGroupSize);
    const groupStart = currentGroup * pageGroupSize + 1;
    const groupEnd = Math.min(groupStart + pageGroupSize - 1, totalPages);

    return (
        <div className="p-8 bg-gray-50 w-full min-h-screen">
            <h2 className="text-2xl font-bold mb-6">리뷰 관리</h2>

            {/* 필터 UI */}
            <div className="flex flex-wrap gap-4 mb-6">
                <button
                    type="button"
                    onClick={() => {
                        setShowHiddenOnly((prev) => !prev);
                        setCurrentPage(1);
                    }}
                    className={`border p-2 text-sm ${
                        showHiddenOnly ? 'bg-red-600 text-white border-red-600' : 'bg-white text-gray-700'
                    }`}
                >
                    숨김만 표시
                </button>
                <select
                    value={selectedRating}
                    onChange={(e) => {
                        setSelectedRating(e.target.value);
                        setCurrentPage(1);
                    }}
                    className="border p-2 text-sm"
                >
                    <option value="">전체 별점</option>
                    <option value="5">5점</option>
                    <option value="4">4점</option>
                    <option value="3">3점</option>
                    <option value="2">2점</option>
                    <option value="1">1점</option>
                </select>
                <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} className="border p-2 text-sm" /> 
                <span>~</span>
                <input type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} className="border p-2 text-sm" />
                <input type="text" placeholder="내용 검색" value={searchKeyword}
                       onChange={(e) => setSearchKeyword(e.target.value)} className="border p-2 text-sm w-60" />
            </div>         

            {/* 목록 테이블 */}
            <table className="table-fixed w-full text-sm bg-white shadow-sm rounded-md overflow-hidden">
                <div className="grid grid-cols-2 gap-6">
                    {currentItems.map((review, index) => (
                        <div
                            key={review.rid}
                            className={`bg-white rounded-lg shadow-md p-4 flex flex-col justify-between ${
                                review.hidden ? 'opacity-70 ring-1 ring-red-200' : ''
                            }`}
                        >
                            <div className="mb-3">
                                <div className="flex items-center gap-2 text-sm text-gray-400 mb-1">
                                    <span>No. {(currentPage -1) * itemsPerPage + 1 + index}</span>
                                    {review.hidden && (
                                        <span className="px-1.5 py-0.5 rounded text-[11px] font-semibold bg-red-100 text-red-700">
                                            숨김
                                        </span>
                                    )}
                                </div>
                                <div className="font-bold text-lg text-gray-800 truncate">{review.title}</div>
                                <div className="text-sm text-gray-500">작성자: <span className="font-medium">{review.id}</span></div>
                                <div className="text-sm text-yellow-600 mt-1">평점: {review.rating}점</div>
                                <div className="text-sm text-gray-600 mt-2 leading-5 max-h-[5rem] overflow-y-auto whitespace-pre-wrap break-words">
                                    {review.content}
                                </div>
                            </div>

                            <div className="flex gap-2 flex-wrap mt-2">
                                {(review.images || []).map((url, i) => (
                                    <div key={`${url}-${i}`} className="relative w-16 h-16">
                                        <img
                                            src={url}
                                            alt={`review-img-${i}`}
                                            className="w-16 h-16 object-cover rounded border"
                                        />
                                        <button
                                            type="button"
                                            onClick={() => handleDeleteImage(review.rid, url)}
                                            className="absolute -top-1.5 -right-1.5 w-5 h-5 rounded-full bg-black text-white text-xs leading-none"
                                            aria-label="이미지 삭제"
                                        >
                                            ×
                                        </button>
                                    </div>
                                ))}
                                {(review.images?.length || 0) < MAX_REVIEW_IMAGES && (
                                    <label className="w-16 h-16 border border-dashed border-gray-300 rounded flex items-center justify-center text-xs text-gray-500 cursor-pointer hover:bg-gray-50">
                                        추가
                                        <input
                                            type="file"
                                            accept="image/*"
                                            multiple
                                            className="hidden"
                                            onChange={(e) => {
                                                handleAddImages(review.rid, e.target.files, review.images?.length || 0);
                                                e.target.value = '';
                                            }}
                                        />
                                    </label>
                                )}
                            </div>

                            <div className="mt-4 flex justify-between items-center text-sm text-gray-500">
                                <span>{review.createdAt?.slice(0, 10)}</span>
                                <div className="flex gap-3">
                                    <button
                                        type="button"
                                        onClick={() => handleToggleHidden(review)}
                                        className={review.hidden ? 'text-emerald-600 hover:underline' : 'text-amber-700 hover:underline'}
                                    >
                                        {review.hidden ? '표시' : '숨김'}
                                    </button>
                                    <button
                                        type="button"
                                        onClick={() => handleDelete(review.rid)}
                                        className="text-red-500 hover:underline"
                                    >
                                        삭제
                                    </button>
                                </div>
                            </div>
                        </div>
                    ))}
                </div>
            </table>

            {/* 페이징 (InquiryList와 동일 패턴) */}
            <div className="flex justify-center gap-2 mt-4 md:mt-8 text-sm">
                {(() => {
                    const maxVisible = 5;
                    let startPage = Math.max(currentPage - 2, 1);
                    let endPage = Math.min(startPage + maxVisible - 1, totalPages);

                    if (endPage - startPage < maxVisible - 1) {
                        startPage = Math.max(endPage - maxVisible + 1, 1);
                    }

                    const pageNumbers = Array.from(
                        { length: endPage - startPage + 1 },
                        (_, i) => startPage + i
                    );

                    return (
                        <div className="flex justify-center gap-1 text-sm font-medium">  
                            {/* 맨 처음 */}
                            <button
                                onClick={() => setCurrentPage(1)}
                                disabled={currentPage === 1}
                                className={`w-8 h-8 border rounded-full flex items-center justify-center 
                                    ${currentPage === 1 
                                        ? 'text-gray-300 border-gray-200' 
                                        : 'text-gray-700 hover:bg-gray-100 border-gray-300'}`}>
                                {'<<'}
                            </button>
                            {/* 이전 */}
                            <button
                                onClick={() => setCurrentPage(prev => prev -1)}
                                disabled={currentPage === 1}
                                className={`w-8 h-8 border rounded-full flex items-center justify-center 
                                    ${currentPage === 1 
                                        ? 'text-gray-300 border-gray-200' 
                                        : 'text-gray-700 hover:bg-gray-100 border-gray-300'}`}>
                                {'<'}
                            </button>

                            {/* 숫자 */}
                            {pageNumbers.map((pageNum) => (
                                <button
                                    key={pageNum}
                                    onClick={() => setCurrentPage(pageNum)}
                                    className={`w-8 h-8 rounded-full border flex items-center justify-center
                                        ${currentPage === pageNum 
                                            ? 'bg-black text-white border-black' 
                                            : 'bg-white text-gray-700 border-gray-300 hover:bg-gray-100'}`}>
                                    <span>{pageNum}</span>
                                </button>
                            ))}

                            {/* 다음 */}
                            <button
                                onClick={() => setCurrentPage(prev => prev + 1)}
                                disabled={currentPage >= totalPages}
                                className={`w-8 h-8 border rounded-full flex items-center justify-center 
                                    ${currentPage === totalPages 
                                        ? 'text-gray-300 border-gray-200' 
                                        : 'text-gray-700 hover:bg-gray-100 border-gray-300'}`}>
                                {'>'}
                            </button>
                            {/* 마지막 */}
                            <button
                                onClick={() => setCurrentPage(totalPages)}
                                disabled={currentPage === totalPages}
                                className={`w-8 h-8 border rounded-full flex items-center justify-center 
                                    ${currentPage === totalPages 
                                        ? 'text-gray-300 border-gray-200' 
                                        : 'text-gray-700 hover:bg-gray-100 border-gray-300'}`}>
                                {'>>'}
                            </button>
                        </div>
                    )
                })()}
            </div>
        </div>
    )
}

export default Admin_ReviewManager;