import useCustomerServers from '../hooks/useCustomerServers';
import useSupportedServers from '../hooks/useSupportedServers';
import { useConnectionHealth } from '../hooks/useConnectionHealth';

/** Mount after authenticated console bootstrap; probes never block navigation. */
export default function ConnectionHealthWarmup() {
  const { data: customerServers } = useCustomerServers();
  const { data: supportedServers } = useSupportedServers();
  useConnectionHealth(customerServers, supportedServers);
  return null;
}
