import React, { useState } from 'react';
import { SupportedServerProperty } from '../models/everyarrow/SupportedServer';
import { EyeIcon, EyeSlashIcon } from '@heroicons/react/24/outline';
import { isSecretConnectionField } from '../utils/connectionFields';

interface KeyValueTableProps {
  data: Record<string, string>;
  supportedServerProperties?: SupportedServerProperty[];
}

const KeyValueTable: React.FC<KeyValueTableProps> = ({
  data,
  supportedServerProperties,
}) => {
  const [showProtected, setShowProtected] = useState(false);

  const isProtected = (key: string) => {
    if (!supportedServerProperties) return false;
    const property = supportedServerProperties.find(
      (prop) => prop.property_key === key
    );
    return property ? isSecretConnectionField(property) : false;
  };

  const renderValue = (key: string, value: unknown) => {
    const protected_ = isProtected(key);
    if (protected_ && !showProtected) {
      return '••••••••';
    }
    return typeof value === 'object'
      ? JSON.stringify(value, null, 2)
      : String(value);
  };

  const hasProtectedFields =
    supportedServerProperties?.some(isSecretConnectionField) ?? false;

  return (
    <div className="bg-transparent rounded-md">
      {hasProtectedFields && (
        <div className="flex justify-end mb-2">
          <button
            onClick={() => setShowProtected(!showProtected)}
            className="inline-flex items-center gap-1 px-2 py-1 text-sm text-gray-600 hover:text-gray-900"
          >
            {showProtected ? (
              <>
                <EyeSlashIcon className="w-4 h-4" />
                Hide protected
              </>
            ) : (
              <>
                <EyeIcon className="w-4 h-4" />
                Show protected
              </>
            )}
          </button>
        </div>
      )}
      <table className="w-full border-collapse">
        <tbody>
          {Object.entries(data).map(([key, value]) => (
            <tr key={key} className="border-b last:border-b-0">
              <td className="px-4 py-2 font-medium text-gray-700">
                {key}
                {isProtected(key) && (
                  <span className="ml-1 text-xs text-gray-500">
                    (protected)
                  </span>
                )}
              </td>
              <td className="px-4 py-2 text-gray-600 whitespace-pre-wrap font-mono">
                {renderValue(key, value)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
};

export default KeyValueTable;
