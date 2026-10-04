import { LoadIndicator } from './everyarrow-controls';
import { cn } from '../utils';

interface LoaderProps {
  visible?: boolean;
  width?: number;
  height?: number;
  center?: boolean;
}

const Loader = (props: LoaderProps) => {
  const { visible, width, height, center = true } = props;

  return (
    <div
      className={cn(
        'w-full h-full',
        center && 'flex justify-center items-center'
      )}
    >
      <LoadIndicator
        visible={visible || true}
        width={width || 40}
        height={height || 40}
      />
    </div>
  );
};

export default Loader;
