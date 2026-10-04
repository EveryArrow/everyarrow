import { ConsoleZoneObjectModel } from '../../models/ConsoleZoneObjectModel';

interface LogoProps {
  toolbarItem: ConsoleZoneObjectModel;
}

// eslint-disable-next-line @typescript-eslint/no-unused-vars
const Logo = (_props: LogoProps) => {
  return (
    <div className="flex items-center justify-center w-full h-full">
      <img 
        width={45} 
        height={75} 
        src="/images/logo.svg" 
        alt="Console Logo" 
        className="mx-auto" 
      />
    </div>
  );
};

export default Logo;
