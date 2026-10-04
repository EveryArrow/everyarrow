import { useState } from 'react';
import { Button, Popup } from '../../../everyarrow-controls';
import { Input } from '../../../input';
import { toast } from 'sonner';
import { insertApiKey } from '../../../../hooks/useApiKeysInsert';

interface AddApiKeyModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSuccess: () => void;
}

export default function AddApiKeyModal({
  isOpen,
  onClose,
  onSuccess,
}: AddApiKeyModalProps) {
  const [formData, setFormData] = useState({ name: '' });
  const [createdKey, setCreatedKey] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = async () => {
    if (!formData.name.trim()) {
      toast.error('Enter a name for this Docker client');
      return;
    }

    setIsSubmitting(true);
    try {
      const key = await insertApiKey(formData.name.trim());

      if (key) {
        setCreatedKey(key);
        onSuccess();
      }
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleCancel = () => {
    setFormData({ name: '' });
    setCreatedKey(null);
    onClose();
  };

  return (
    <Popup
      visible={isOpen}
      onHiding={handleCancel}
      dragEnabled={false}
      closeOnOutsideClick={true}
      showTitle={true}
      title="Create Docker Cloud Key"
      width={520}
      height="auto"
    >
      <div className="p-4">
        <p className="mb-4 text-sm text-gray-600">
          This key lets a local EveryArrow Docker console use the hosted
          platform as your signed-in account. It is automatically scoped to your
          customer; no console or application selection is required.
        </p>
        <label className="grid gap-1 text-sm font-medium text-slate-700">
          <span>Name</span>
          <Input
            required
            value={formData.name}
            placeholder="Example: Laptop"
            onChange={(event) => setFormData({ name: event.currentTarget.value })}
          />
        </label>

        {createdKey && (
          <div className="mt-4">
            <label className="block text-sm font-medium text-gray-700 mb-1">
              New Key
            </label>
            <div className="space-y-2">
              <code className="block break-all rounded-md border border-gray-300 bg-gray-50 px-3 py-2 text-sm text-gray-900">
                {createdKey}
              </code>
              <div className="flex gap-2 justify-end">
                <Button
                  text="Copy"
                  type="normal"
                  onClick={() => {
                    if (createdKey) {
                      navigator.clipboard.writeText(createdKey);
                      toast.success('API key copied to clipboard');
                    } else {
                      toast.error('No API key to copy');
                    }
                  }}
                  disabled={isSubmitting || !createdKey}
                />
                <Button
                  text="Copy .env value"
                  type="normal"
                  onClick={() => {
                    navigator.clipboard.writeText(
                      `EVERYARROW_PLATFORM_API_KEY=${createdKey}`
                    );
                    toast.success('Docker .env value copied to clipboard');
                  }}
                  disabled={isSubmitting || !createdKey}
                />
              </div>
            </div>
          </div>
        )}

        <div className="bg-yellow-50 border border-yellow-200 rounded-md p-3 mt-4">
          <div className="flex">
            <div className="flex-shrink-0">
              <svg
                className="h-5 w-5 text-yellow-400"
                viewBox="0 0 20 20"
                fill="currentColor"
              >
                <path
                  fillRule="evenodd"
                  d="M8.257 3.099c.765-1.36 2.722-1.36 3.486 0l5.58 9.92c.75 1.334-.213 2.98-1.742 2.98H4.42c-1.53 0-2.493-1.646-1.743-2.98l5.58-9.92zM11 13a1 1 0 11-2 0 1 1 0 012 0zm-1-8a1 1 0 00-1 1v3a1 1 0 002 0V6a1 1 0 00-1-1z"
                  clipRule="evenodd"
                />
              </svg>
            </div>
            <div className="ml-3">
              <h3 className="text-sm font-medium text-yellow-800">
                Important Notice
              </h3>
              <div className="mt-2 text-sm text-yellow-700">
                <p>
                  The secret is shown only once. Put it in the generated Docker
                  project&apos;s <code>.env</code> as{' '}
                  <code>EVERYARROW_PLATFORM_API_KEY</code>. Never put it in
                  browser runtime config or commit it to source control.
                </p>
              </div>
            </div>
          </div>
        </div>

        <div className="flex justify-end space-x-3 mt-6">
          <Button
            text="Cancel"
            type="normal"
            onClick={handleCancel}
            disabled={isSubmitting}
          />
          <Button
            text={createdKey ? 'Done' : 'Create Key'}
            type="default"
            onClick={createdKey ? handleCancel : handleSubmit}
            disabled={isSubmitting}
          />
        </div>
      </div>
    </Popup>
  );
}
