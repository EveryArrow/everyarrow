export class InstrumentExecution {
  /**
   * The unique identifier.
   */
  id: string;

  /**
   * The instrument unit identifier.
   */
  instrument_unit_id: string;

  /**
   * The start time of the execution.
   */
  start_time: string;

  /**
   * The end time of the execution.
   */
  end_time: string;

  /**
   * The exception message, if any occurred.
   */
  exception: string;

  /**
   * The runtime environment used for the execution.
   */
  runtime_env: string;

  /**
   * A custom JSON object with additional properties.
   */
  custom_json_object: object | null;

  /**
   * The customer identifier.
   */
  customer_id: string;

  /**
   * Parameterized constructor.
   *
   * @param id The unique identifier.
   * @param instrumentUnitId The instrument unit identifier.
   * @param startTime The start time of the execution.
   * @param endTime The end time of the execution.
   * @param exception The exception message, if any.
   * @param runtimeEnv The runtime environment used.
   * @param customJsonObject A custom JSON object with additional properties.
   * @param customerId The customer identifier.
   */
  constructor(
    id: string = '',
    instrumentUnitId: string = '',
    startTime: string = '',
    endTime: string = '',
    exception: string = '',
    runtimeEnv: string = '',
    customJsonObject: object | null = {},
    customerId: string = ''
  ) {
    this.id = id;
    this.instrument_unit_id = instrumentUnitId;
    this.start_time = startTime;
    this.end_time = endTime;
    this.exception = exception;
    this.runtime_env = runtimeEnv;
    this.custom_json_object = customJsonObject;
    this.customer_id = customerId;
  }
}
