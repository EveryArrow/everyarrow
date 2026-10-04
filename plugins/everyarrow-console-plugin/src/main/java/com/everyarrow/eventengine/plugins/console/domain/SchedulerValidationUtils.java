package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.google.gson.JsonObject;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class SchedulerValidationUtils {
    private SchedulerValidationUtils() {
    }

    public enum Frequency {
        DAILY,
        WEEKLY,
        MONTHLY,
        YEARLY
    }

    public static void validate(ServiceCall serviceCall) {
        JsonObject params = serviceCall.getParams();

        if (switch (serviceCall.getType()) {
            case "start_pipeline_metadata_group", "schedule_pipeline_metadata_group",
                 "update_pipeline_metadata_group_schedule", "delete_pipeline_metadata_group_schedule" -> true;
            default -> false;
        }) {
            if (!params.has("project_id") || params.get("project_id").isJsonNull()
                    || params.get("project_id").getAsString().isBlank()) {
                throw new RuntimeException("project_id is required");
            }
        }

        switch (serviceCall.getType()) {
            case "start_pipeline_metadata_group" -> {
                if (!params.has("pipelineMetadataGroupId")) {
                    throw new RuntimeException(
                            "pipelineMetadataGroupId is required for scheduling Pipeline Metadata Group");
                }
            }
            case "schedule_pipeline_metadata_group" -> {
                if (!params.has("pipelineMetadataGroupId")) {
                    throw new RuntimeException(
                            "pipelineMetadataGroupId is required for scheduling Pipeline Metadata Group");
                }

                if (!params.has("frequency")) {
                    throw new RuntimeException("frequency is required");
                }

                String frequency = params.get("frequency").getAsString().toUpperCase();

                validateTimestamp(params, "startAt");

                if (params.has("endAt"))
                    validateTimestamp(params, "endAt");

                switch (Frequency.valueOf(frequency)) {
                    case DAILY:
                        break;

                    case WEEKLY:
                        validateDaysOfWeek(params);
                        break;

                    case MONTHLY:
                        validateDayOfMonth(params);
                        break;

                    case YEARLY:
                        validateDayOfMonth(params);
                        validateMonth(params);
                        break;

                    default:
                        throw new RuntimeException("Invalid frequency type: " + frequency);
                }
            }
            case "update_pipeline_metadata_group_schedule" -> {
                if (!params.has("scheduleId")) {
                    throw new RuntimeException("scheduleId is required for updating schedules");
                }

                if (!params.has("frequency")) {
                    throw new RuntimeException("frequency is required");
                }

                String frequency = params.get("frequency").getAsString().toUpperCase();

                validateTimestamp(params, "startAt");

                if (params.has("endAt"))
                    validateTimestamp(params, "endAt");

                switch (Frequency.valueOf(frequency)) {
                    case DAILY:
                        break;

                    case WEEKLY:
                        validateDaysOfWeek(params);
                        break;

                    case MONTHLY:
                        validateDayOfMonth(params);
                        break;

                    case YEARLY:
                        validateDayOfMonth(params);
                        validateMonth(params);
                        break;

                    default:
                        throw new RuntimeException("Invalid frequency type: " + frequency);
                }
            }
            case "delete_pipeline_metadata_group_schedule" -> {
                if (!params.has("scheduleId")) {
                    throw new RuntimeException("scheduleId is required for deleting schedules");
                }
            }
            default -> {
                // Other event types don't require specific validation here
            }
        }
    }

    private static void validateTimestamp(JsonObject params, String fieldName) {
        try {
            ZonedDateTime.parse(params.get(fieldName).getAsString());
        } catch (Exception e) {
            throw new RuntimeException("Invalid timestamp format for " + fieldName);
        }
    }

    private static void validateDaysOfWeek(JsonObject params) {
        if (!params.has("daysOfWeek")) {
            throw new RuntimeException("daysOfWeek is required for weekly schedules");
        }

        String[] daysOfWeekArray = params.get("daysOfWeek").getAsString().toUpperCase().split(",");
        List<String> validDays = Arrays.asList("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT");

        for (String dayOfWeek : daysOfWeekArray) {
            if (!validDays.contains(dayOfWeek)) {
                throw new RuntimeException("Invalid day of the week: " + dayOfWeek);
            }
        }
    }

    private static void validateDayOfMonth(JsonObject params) {
        if (!params.has("dayOfMonth")) {
            throw new RuntimeException("dayOfMonth is required for monthly and yearly schedules");
        }

        int dayOfMonth = params.get("dayOfMonth").getAsInt();
        if (dayOfMonth < 1 || dayOfMonth > 31) {
            throw new RuntimeException("dayOfMonth must be between 1 and 31");
        }
    }

    private static void validateMonth(JsonObject params) {
        if (!params.has("month")) {
            throw new RuntimeException("month is required for yearly schedules");
        }

        String month = params.get("month").getAsString().toUpperCase(Locale.ENGLISH);
        List<String> validMonths = Arrays.asList(
                "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
                "JUL", "AUG", "SEP", "OCT", "NOV", "DEC");

        if (!validMonths.contains(month)) {
            throw new RuntimeException("Invalid month: " + month);
        }
    }
}
