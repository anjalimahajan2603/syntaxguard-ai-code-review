import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import api, { extractErrorMessage } from '../api/client';
import { formatDate } from '../components/Badges';
import type { GitHubRepo, RepositoryConnection } from '../types';

export default function RepositoriesPage() {
  const [connected, setConnected] = useState<RepositoryConnection[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [available, setAvailable] = useState<GitHubRepo[] | null>(null);
  const [loadingAvailable, setLoadingAvailable] = useState(false);
  const [busyKey, setBusyKey] = useState<string | null>(null);

  const loadConnected = useCallback(async () => {
    try {
      const res = await api.get<RepositoryConnection[]>('/repositories');
      setConnected(res.data);
      setError(null);
    } catch (err) {
      setError(extractErrorMessage(err, 'Could not load connected repositories'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadConnected();
  }, [loadConnected]);

  const browseAvailable = async () => {
    setLoadingAvailable(true);
    setError(null);
    setNotice(null);
    try {
      const res = await api.get<GitHubRepo[]>('/repositories/github/available');
      setAvailable(res.data);
    } catch (err) {
      setError(extractErrorMessage(err, 'Could not load repositories from GitHub'));
    } finally {
      setLoadingAvailable(false);
    }
  };

  const connect = async (repo: GitHubRepo) => {
    if (!repo.owner) {
      setError('Repository owner is missing from the GitHub response');
      return;
    }
    setBusyKey(`connect-${repo.id}`);
    setError(null);
    setNotice(null);
    try {
      await api.post<RepositoryConnection>('/repositories', { owner: repo.owner, name: repo.name });
      setNotice(`Connected ${repo.fullName}`);
      await loadConnected();
      setAvailable((current) =>
        current ? current.map((item) => (item.id === repo.id ? { ...item, connected: true } : item)) : current,
      );
    } catch (err) {
      setError(extractErrorMessage(err, `Could not connect ${repo.fullName}`));
    } finally {
      setBusyKey(null);
    }
  };

  const disconnect = async (repo: RepositoryConnection) => {
    if (!window.confirm(`Disconnect ${repo.fullName}? SyntaxGuard will stop receiving webhook events for it.`)) {
      return;
    }
    setBusyKey(`disconnect-${repo.id}`);
    setError(null);
    setNotice(null);
    try {
      await api.delete(`/repositories/${repo.id}`);
      setNotice(`Disconnected ${repo.fullName}`);
      await loadConnected();
      setAvailable((current) =>
        current ? current.map((item) => (item.id === repo.githubRepoId ? { ...item, connected: false } : item)) : current,
      );
    } catch (err) {
      setError(extractErrorMessage(err, `Could not disconnect ${repo.fullName}`));
    } finally {
      setBusyKey(null);
    }
  };

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1>Repositories</h1>
          <p className="muted">Connect GitHub repositories so pull requests are reviewed manually or via webhooks.</p>
        </div>
        <button
          type="button"
          className="btn btn-primary"
          onClick={() => void browseAvailable()}
          disabled={loadingAvailable}
        >
          {loadingAvailable ? 'Loading from GitHub…' : 'Browse GitHub repositories'}
        </button>
      </div>

      {error && <div className="alert alert-error">{error}</div>}
      {notice && <div className="alert alert-success">{notice}</div>}

      {available && (
        <div className="card table-wrap">
          <div className="card-head table-head">
            <h2>GitHub repositories</h2>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => setAvailable(null)}>
              Hide
            </button>
          </div>
          {available.length === 0 ? (
            <div className="empty">The GitHub token has no repositories available.</div>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Repository</th>
                  <th>Branch</th>
                  <th>Visibility</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {available.map((repo) => (
                  <tr key={repo.id}>
                    <td>
                      <strong>{repo.fullName}</strong>
                      {repo.description && <div className="muted small">{repo.description}</div>}
                    </td>
                    <td className="mono small">{repo.defaultBranch || '—'}</td>
                    <td>
                      <span className={`badge ${repo.privateRepository ? 'badge-warning' : 'badge-muted'}`}>
                        {repo.privateRepository ? 'PRIVATE' : 'PUBLIC'}
                      </span>
                    </td>
                    <td className="nowrap">
                      {repo.connected ? (
                        <span className="badge badge-success">CONNECTED</span>
                      ) : (
                        <button
                          type="button"
                          className="btn btn-primary btn-sm"
                          onClick={() => void connect(repo)}
                          disabled={busyKey === `connect-${repo.id}`}
                        >
                          {busyKey === `connect-${repo.id}` ? 'Connecting…' : 'Connect'}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      <div className="card">
        <div className="card-head table-head">
          <h2>Connected repositories</h2>
          <span className="badge badge-muted">{connected.length}</span>
        </div>
        {loading ? (
          <div className="page-loader">Loading connected repositories…</div>
        ) : connected.length === 0 ? (
          <div className="empty">
            No repositories connected yet. Use “Browse GitHub repositories” to pick one.
          </div>
        ) : (
          <div className="repo-grid">
            {connected.map((repo) => (
              <div key={repo.id} className="repo-card">
                <div className="card-head">
                  <div>
                    <h3>{repo.fullName}</h3>
                    {repo.description && <p className="muted small">{repo.description}</p>}
                  </div>
                  <div className="badge-row">
                    <span className={`badge ${repo.active ? 'badge-success' : 'badge-muted'}`}>
                      {repo.active ? 'ACTIVE' : 'INACTIVE'}
                    </span>
                    <span className={`badge ${repo.webhookEnabled ? 'badge-info' : 'badge-warning'}`}>
                      {repo.webhookEnabled ? 'WEBHOOK ON' : 'WEBHOOK OFF'}
                    </span>
                  </div>
                </div>
                <dl className="meta">
                  <div>
                    <dt>Default branch</dt>
                    <dd className="mono small">{repo.defaultBranch || '—'}</dd>
                  </div>
                  <div>
                    <dt>Connected</dt>
                    <dd className="small">{formatDate(repo.connectedAt)}</dd>
                  </div>
                  <div>
                    <dt>GitHub</dt>
                    <dd className="small">
                      {repo.htmlUrl ? (
                        <a href={repo.htmlUrl} target="_blank" rel="noreferrer">
                          Open repo
                        </a>
                      ) : (
                        '—'
                      )}
                    </dd>
                  </div>
                </dl>
                <div className="button-row">
                  <Link className="btn btn-primary btn-sm" to={`/repositories/${repo.id}/pulls`}>
                    View open pull requests
                  </Link>
                  <Link className="btn btn-ghost btn-sm" to={`/reviews?repositoryId=${repo.id}`}>
                    Reviews
                  </Link>
                  {repo.active && (
                    <button
                      type="button"
                      className="btn btn-ghost btn-sm btn-danger-ghost"
                      onClick={() => void disconnect(repo)}
                      disabled={busyKey === `disconnect-${repo.id}`}
                    >
                      {busyKey === `disconnect-${repo.id}` ? 'Disconnecting…' : 'Disconnect'}
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
