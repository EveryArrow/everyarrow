import { usePerchStore } from '../../store/perchStore';

const PerchInternalTrafficToggle = ({
  inverted = false,
}: {
  inverted?: boolean;
}) => {
  const { filterSettings, updateFilterSettings } = usePerchStore();
  const checked = filterSettings.hide_internal_traffic ?? true;

  return (
    <label
      className={`flex cursor-pointer items-center gap-2 whitespace-nowrap text-sm font-medium ${inverted ? 'text-white' : 'text-slate-700'}`}
    >
      <input
        type="checkbox"
        checked={checked}
        onChange={(event) =>
          updateFilterSettings({
            hide_internal_traffic: event.target.checked,
          })
        }
        className="h-4 w-4 accent-orange-500"
      />
      Hide internal traffic
    </label>
  );
};

export default PerchInternalTrafficToggle;
