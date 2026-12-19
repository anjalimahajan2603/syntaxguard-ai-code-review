import { useState } from 'react';
import { Navigate, useSearchParams } from 'react-router-dom';
import api, { extractErrorMessage } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import type { GitHubAuthorizeResponse } from '../types';

const ERROR_MESSAGES: Record<string, string> = {
  oauth_failed: 'GitHub sign-in failed or was cancelled. Please try again.',
  access_denied: 'You denied access to your GitHub account.',
  invalid_state: 'The sign-in link expired or could not be verified. Please start again.',
  missing_code: 'GitHub did not return an authorization code. Please try again.',
  missing_token: 'The sign-in callback did not include a session token. Please try again.',
  github_not_configured:
    'GitHub OAuth is not configured on the server yet. Set GITHUB_CLIENT_ID, GITHUB_CLIENT_SECRET and GITHUB_OAUTH_REDIRECT_URI.',
};

export default function LoginPage() {
  const { user, loading } = useAuth();
  const [searchParams] = useSearchParams();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const errorCode = searchParams.get('error');
  const callbackError = errorCode ? ERROR_MESSAGES[errorCode] || `Sign-in error: ${errorCode}` : null;

  if (loading) {
    return (
      <div className="auth-page">
        <div className="page-loader">Checking your session…</div>
      </div>
    );
  }
  if (user) {
    return <Navigate to="/" replace />;
  }

  const startGithubLogin = async () => {
    setBusy(true);
    setError(null);
    try {
      const res = await api.get<GitHubAuthorizeResponse>('/auth/github/login');
      window.location.assign(res.data.authorizeUrl);
    } catch (err) {
      const message = extractErrorMessage(err, 'Could not start GitHub sign-in');
      setError(
        message.toLowerCase().includes('not configured') || message.toLowerCase().includes('github oauth')
          ? ERROR_MESSAGES.github_not_configured
          : message,
      );
      setBusy(false);
    }
  };

  return (
    <div className="auth-page">
      <div className="auth-card">
        <div className="brand brand-lg">
          <span className="brand-mark">SG</span>
          SyntaxGuard
        </div>
        <h1>AI-powered code review for GitHub pull requests</h1>
        <p className="muted">
          Sign in with GitHub to connect repositories. SyntaxGuard catches bugs, code smells and
          refactoring opportunities with structured severity levels and file/line references, using
          deterministic rules plus an optional AI reviewer — including Java and Spring Boot best practices.
        </p>
        {(callbackError || error) && <div className="alert alert-error">{error || callbackError}</div>}
        <button type="button" className="btn btn-primary btn-block github-btn" onClick={startGithubLogin} disabled={busy}>
          {busy ? 'Redirecting to GitHub…' : 'Continue with GitHub'}
        </button>
        <p className="muted small">
          SyntaxGuard requests <code>repo</code> and <code>read:user</code> scopes so it can read pull request
          diffs and register webhooks on repositories you choose to connect.
        </p>
      </div>
    </div>
  );
}
