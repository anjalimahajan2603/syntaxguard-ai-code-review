import { useEffect } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

export default function AuthCallbackPage() {
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const { completeLogin } = useAuth();
  const token = searchParams.get('token');

  useEffect(() => {
    if (token) {
      completeLogin(token);
      navigate('/', { replace: true });
    } else {
      navigate('/login?error=missing_token', { replace: true });
    }
  }, [token, completeLogin, navigate]);

  return (
    <div className="auth-page">
      <div className="auth-card">
        <h1>Signing you in…</h1>
        <p className="muted">Finishing GitHub authentication and loading your SyntaxGuard session.</p>
      </div>
    </div>
  );
}
