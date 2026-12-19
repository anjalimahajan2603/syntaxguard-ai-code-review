import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

export default function Layout() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark">SG</span>
          SyntaxGuard
        </div>
        <nav className="nav">
          <NavLink to="/" end>
            Dashboard
          </NavLink>
          <NavLink to="/repositories">Repositories</NavLink>
          <NavLink to="/reviews">Reviews</NavLink>
        </nav>
        <div className="topbar-user">
          {user?.avatarUrl && <img className="avatar" src={user.avatarUrl} alt="" />}
          <span className="muted">@{user?.login}</span>
          <button type="button" className="btn btn-ghost" onClick={handleLogout}>
            Logout
          </button>
        </div>
      </header>
      <main className="content">
        <Outlet />
      </main>
      <footer className="footer muted">
        SyntaxGuard · bugs, code smells and refactoring suggestions with severity levels and line references
      </footer>
    </div>
  );
}
