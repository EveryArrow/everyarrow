/* eslint-disable react/prop-types */
import { useState, useEffect, useRef } from 'react';
import * as MdIcons from 'react-icons/md';
import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';
import { useUserStore } from '../../store/userStore';
import { useNotificationStore } from '../../store/notificationStore';

interface NotificationDropdownProps {
  toolbarItem: ConsoleZoneObjectModel;
}

const NotificationDropdown: React.FC<NotificationDropdownProps> = ({
  toolbarItem,
}) => {
  const notificationList = useNotificationStore(
    (state) => state.notificationList
  );
  const user = useUserStore((state) => state.userInfo);
  const [isDropdownActive, setIsDropdownActive] = useState<boolean>(false);
  const dropdownRef = useRef<HTMLDivElement>(null); // Ref for the dropdown

  const IconComponent =
    (toolbarItem?.ui_icon
      ? MdIcons[toolbarItem.ui_icon as keyof typeof MdIcons]
      : undefined) || MdIcons.MdNotificationsNone;

  const toggleDropdown = () => {
    setIsDropdownActive((prevState) => !prevState);
  };

  // Close dropdown if user clicks outside of it.
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (
        dropdownRef.current &&
        !dropdownRef.current.contains(event.target as Node)
      ) {
        setIsDropdownActive(false);
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, []);

  // Handle clicks outside the dropdown
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (
        dropdownRef.current &&
        !dropdownRef.current.contains(event.target as Node)
      ) {
        setIsDropdownActive(false);
      }
    };

    if (isDropdownActive) {
      document.addEventListener('mousedown', handleClickOutside);
    }

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, [isDropdownActive]);

  return (
    <div className="relative" ref={dropdownRef}>
      <button
        onClick={toggleDropdown}
        className="text-2xl cursor-pointer rounded-md p-2 focus:outline-none hover:bg-white/10"
        aria-label="Toggle notifications"
      >
        <IconComponent />
      </button>
      {isDropdownActive && (
        <div
          className="absolute right-0 bg-white w-96 p-5 shadow rounded z-50"
          role="menu"
        >
          <div className="flex items-center justify-between">
            <span className="text-xl text-black font-semibold">
              {`Notifications (${notificationList.length} new)`}
            </span>
          </div>
          {notificationList.length > 0 ? (
            <div className="mt-5 flex flex-col space-y-2">
              {notificationList.map((notification, index) => (
                <div
                  key={index}
                  className="flex gap-4 items-center p-2 border-b last:border-b-0 rounded hover:bg-gray-100 cursor-pointer"
                  role="menuitem"
                  tabIndex={0}
                >
                  <img
                    className="h-9 w-9 rounded-full"
                    src={'/default-profile.png'}
                    alt={user?.display_name || 'User profile'}
                  />
                  <span className="text-black">{notification}</span>
                </div>
              ))}
            </div>
          ) : (
            <p className="mt-5 text-black">There are no new notifications.</p>
          )}
        </div>
      )}
    </div>
  );
};

export default NotificationDropdown;
