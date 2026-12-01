import { Navigate, Outlet } from 'react-router-dom';
import { useEffect, useState } from 'react';
import axios from 'axios';
import { useMember } from '../../context/MemberContext';

const MemberRoute = () => {
    const { member, setMember } = useMember();
    const [checking, setChecking] = useState(!member?.id);
    const API = process.env.REACT_APP_API_BASE;

    useEffect(() => {
        if (member?.id) {
        setChecking(false);
        return;
    }

    axios.get(`${API}/member/me`, { withCredentials: true })
        .then((res) => {
            if (res.data?.id) setMember(res.data);
        })
        .finally(() => setChecking(false));
    }, [member, setMember, API]);

    if (checking) return null;

    if (!member?.id) {
        return <Navigate to="/userLogin" replace />;
    }

    return <Outlet />;
};

export default MemberRoute;