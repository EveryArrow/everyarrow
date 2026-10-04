import { useEffect, useRef, useState } from 'react';
import { MdKeyboardArrowDown, MdLogout, MdManageAccounts } from 'react-icons/md';
import { useUserStore } from '../../store/userStore';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { useAuthProvider } from '../../hooks/useAuthProvider';
import { getRuntimeConfig } from '../../config/runtimeConfig';
import './UserDropdown.css';

const AUTH_PROVIDER = 'keycloak';

interface UserDropdownProps {
  toolbarItem: ConsoleZoneObjectModel;
}

const UserDropdown = ({ toolbarItem }: UserDropdownProps) => {
  const { logout } = useAuthProvider(AUTH_PROVIDER);
  const user = useUserStore((state) => state.userInfo);
  const [isOpen, setIsOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);
  const displayName = user?.display_name || user?.email || 'Signed-in user';
  const initial = displayName.trim().charAt(0).toUpperCase() || 'U';

  useEffect(() => {
    const closeMenu = (event: MouseEvent) => {
      if (
        menuRef.current &&
        !menuRef.current.contains(event.target as Node)
      ) {
        setIsOpen(false);
      }
    };

    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setIsOpen(false);
      }
    };

    document.addEventListener('mousedown', closeMenu);
    document.addEventListener('keydown', closeOnEscape);
    return () => {
      document.removeEventListener('mousedown', closeMenu);
      document.removeEventListener('keydown', closeOnEscape);
    };
  }, []);

  const openProfile = () => {
    const keycloakUrl = getRuntimeConfig('VITE_KEYCLOAK_URL').replace(/\/$/, '');
    const realm = encodeURIComponent(getRuntimeConfig('VITE_KEYCLOAK_REALM'));
    window.location.assign(`${keycloakUrl}/realms/${realm}/account/`);
  };

  return (
    <div className="user-menu" ref={menuRef}>
      <button
        id="user-avatar"
        className="user-menu-trigger"
        type="button"
        aria-label={toolbarItem.name || 'User menu'}
        aria-haspopup="menu"
        aria-expanded={isOpen}
        onClick={() => setIsOpen((open) => !open)}
      >
        <span className="user-menu-avatar" aria-hidden="true">
          {initial}
        </span>
        <span className="user-menu-trigger-name">{displayName}</span>
        <MdKeyboardArrowDown
          className={`user-menu-chevron${isOpen ? ' is-open' : ''}`}
          aria-hidden="true"
        />
      </button>

      {isOpen ? (
        <div className="user-menu-popover" role="menu">
          <div className="user-menu-identity">
            <span className="user-menu-avatar user-menu-avatar-large" aria-hidden="true">
              {initial}
            </span>
            <div className="user-menu-identity-copy">
              <strong>{displayName}</strong>
              {user?.email && user.email !== displayName ? (
                <span>{user.email}</span>
              ) : null}
            </div>
          </div>

          <div className="user-menu-actions">
            <button
              type="button"
              role="menuitem"
              className="user-menu-action"
              onClick={openProfile}
            >
              <MdManageAccounts aria-hidden="true" />
              <span>
                <strong>Manage profile</strong>
                <small>Account, password and security</small>
              </span>
            </button>
            <button
              type="button"
              role="menuitem"
              className="user-menu-action user-menu-signout"
              onClick={() => logout()}
            >
              <MdLogout aria-hidden="true" />
              <span>
                <strong>Sign out</strong>
                <small>End this EveryArrow session</small>
              </span>
            </button>
          </div>
        </div>
      ) : null}
    </div>
  );
};

export default UserDropdown;
