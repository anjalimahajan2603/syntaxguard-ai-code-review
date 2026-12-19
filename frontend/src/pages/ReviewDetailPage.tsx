import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import api, { extractErrorMessage } from '../api/client';
import { SeverityBadge, SourceBadge, StatusBadge, formatDate, scoreClass } from '../components/Badges';
import type { ReviewDetail } from '../types';

export default function ReviewDetailPage() {
  const { reviewId } = useParams<{ reviewId: string }>();
  const [review, setReview] = useState<ReviewDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(
    async (silent = false) => {
      if (!reviewId) return;
      if (!silent) setLoading(true);
      try {
        const res = await api.get<ReviewDetail>(`/reviews/${reviewId}`);
        setReview(res.data);
        setError(null);
      } catch (err) {
        setError(extractErrorMessage(err, 'Could not load the review'));
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [reviewId],
  );

  useEffect(() => {
    void load();
  }, [load]);

  const isPending = review?.status === 'PENDING';
  useEffect(() => {
    if (!isPending) return undefined;
    const timer = window.setInterval(() => {
      void load(true);
    }, 2500);
    return () => window.clearInterval(timer);
  }, [isPending, load]);

  if (loading) {
    return <div className="page-loader">Loading review…</div>;
  }
  if (error || !review) {
    return (
      <div className="page">
        <div className="alert alert-error">{error || 'Review not found'}</div>
        <div>
          <Link to="/reviews" className="btn btn-ghost btn-sm">
            Back to reviews
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <div className="breadcrumbs small">
            <Link to="/reviews">Reviews</Link> / <span>{review.repositoryFullName}#{review.prNumber}</span>
          </div>
          <h1>
            {review.prTitle || `Pull request #${review.prNumber}`}{' '}
            <span className="muted">#{review.prNumber}</span>
          </h1>
          <p className="muted">
            {review.repositoryFullName}
            {review.prAuthor ? ` · opened by @${review.prAuthor}` : ''}
            {review.htmlUrl && (
              <>
                {' · '}
                <a href={review.htmlUrl} target="_blank" rel="noreferrer">
                  View on GitHub
                </a>
              </>
            )}
          </p>
        </div>
        <div className="button-row">
          <button
            type="button"
            className="btn btn-ghost btn-sm"
            onClick={() => void load()}
            disabled={isPending}
          >
            Refresh
          </button>
          <Link to={`/repositories/${review.repositoryId}/pulls`} className="btn btn-ghost btn-sm">
            Repository pull requests
          </Link>
        </div>
      </div>

      <div className="card review-summary-card">
        <div className="review-score-box">
          <span className={`review-score ${scoreClass(review.score)}`}>
            {review.score !== null ? review.score : '—'}
          </span>
          <span className="muted small">out of 100</span>
        </div>
        <div className="stack">
          <div className="badge-row">
            <StatusBadge status={review.status} />
            <span className="badge badge-muted">{review.triggerSource}</span>
            {review.triggeredBy && <span className="muted small">by @{review.triggeredBy}</span>}
          </div>
          <p>{review.summary || (isPending ? 'Review is queued and waiting for a worker thread…' : 'No summary available.')}</p>
          <dl className="meta">
            <div>
              <dt>Head branch</dt>
              <dd className="mono small">{review.headBranch || '—'}</dd>
            </div>
            <div>
              <dt>Base branch</dt>
              <dd className="mono small">{review.baseBranch || '—'}</dd>
            </div>
            <div>
              <dt>Head commit</dt>
              <dd className="mono small">{review.headSha ? review.headSha.slice(0, 10) : '—'}</dd>
            </div>
            <div>
              <dt>Files changed</dt>
              <dd>{review.filesChanged}</dd>
            </div>
            <div>
              <dt>Findings</dt>
              <dd>
                {review.findings.length}
                {review.criticalCount > 0 && <span className="badge badge-danger ml">{review.criticalCount} critical</span>}
                {review.highCount > 0 && <span className="badge badge-warning ml">{review.highCount} high</span>}
              </dd>
            </div>
            <div>
              <dt>Created</dt>
              <dd className="small">{formatDate(review.createdAt)}</dd>
            </div>
          </dl>
        </div>
      </div>

      {isPending && (
        <div className="alert alert-warning">
          The review is in progress. This page refreshes automatically every few seconds while SyntaxGuard fetches
          the diff from GitHub and runs the rule engine{review.triggerSource === 'MANUAL' ? '' : ' (triggered by a webhook)'}.
        </div>
      )}

      {review.status === 'FAILED' && (
        <div className="alert alert-error">
          The review did not complete. The message above contains the failure reason — check GitHub access, the diff size
          and the server logs, then trigger a new review.
        </div>
      )}

      <div className="stack">
        <div className="card-head">
          <h2>Findings</h2>
          <span className="muted small">
            Ordered by severity · deterministic rules{review.findings.some((f) => f.source === 'AI') ? ' + AI reviewer' : ''}
          </span>
        </div>

        {review.findings.length === 0 ? (
          <div className="empty">
            {isPending ? 'Findings will appear once the review completes.' : 'No issues were detected in the added lines of this pull request.'}
          </div>
        ) : (
          review.findings.map((finding) => (
            <div key={finding.id} className="card finding-card">
              <div className="card-head">
                <div className="badge-row">
                  <SeverityBadge severity={finding.severity} />
                  <SourceBadge source={finding.source} />
                  <span className="badge badge-muted">{finding.category}</span>
                  <span className="mono small muted">{finding.ruleId}</span>
                </div>
                {finding.filePath && (
                  <span className="mono small finding-location">
                    {finding.filePath}
                    {finding.lineNumber !== null ? `:${finding.lineNumber}` : ''}
                  </span>
                )}
              </div>
              <h3>{finding.title}</h3>
              <p className="finding-description">{finding.description}</p>
              {finding.suggestion && (
                <p className="finding-suggestion">
                  <strong>Suggested fix: </strong>
                  {finding.suggestion}
                </p>
              )}
            </div>
          ))
        )}
      </div>
    </div>
  );
}
