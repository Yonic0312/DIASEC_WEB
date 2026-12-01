import { useNavigate } from 'react-router-dom';

const NotFound = () => {
    const navigate = useNavigate();

    return (
        <div className="flex flex-col items-center w-full mt-20 mb-16 px-4">
            <div className="bg-white border rounded-2xl p-10 text-center w-full max-w-md">
                <p className="text-sm tracking-widest text-gray-400 mb-2">404</p>
                <h2 className="sm:text-2xl text-xl font-bold mb-4">페이지를 찾을 수 없습니다</h2>
                <p className="sm:text-base text-[12px] text-gray-700 mb-6">
                    주소가 변경되었거나 잘못된 주소입니다.
                    <br />
                    메인에서 상품을 보거나 검색해 보세요.
                </p>
                <div className="flex flex-col sm:flex-row sm:text-base text-[14px] gap-3 justify-center">
                    <button
                        type="button"
                        onClick={() => navigate('/')}
                        className="bg-black text-white px-6 py-2 rounded hover:bg-gray-800 transition"
                    >
                        메인으로
                    </button>
                </div>
            </div>
        </div>
    );
};

export default NotFound;
