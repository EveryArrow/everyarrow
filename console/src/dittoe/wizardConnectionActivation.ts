export const createAndActivateWizardConnection = async (
  createConnection: () => Promise<number | null>,
  activateConnection: (customerServerId: number) => void
): Promise<number | null> => {
  const customerServerId = await createConnection();
  if (customerServerId == null) return null;

  activateConnection(customerServerId);
  return customerServerId;
};
