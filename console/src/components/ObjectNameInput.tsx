import { useEffect, useId, useRef, type InputHTMLAttributes } from 'react';
import { objectNameError, type ObjectNameRules } from '../dittoe/objectNameRules';

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'value'> & {
  value: string;
  rules?: ObjectNameRules | undefined;
};

/** Independent panels consume connector metadata; they do not own naming policies. */
export default function ObjectNameInput({ value, rules, ...props }: Props) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const error = value || props.required ? objectNameError(value, rules) : null;
  useEffect(() => { input.current?.setCustomValidity(error ?? ''); }, [error]);
  return <>
    <input {...props} ref={input} value={value}
      aria-invalid={Boolean(error)}
      aria-describedby={[props['aria-describedby'], error ? id : undefined].filter(Boolean).join(' ') || undefined} />
    {error && <span id={id} role="alert" className="mt-1 block text-sm text-red-700">{error}</span>}
  </>;
}
