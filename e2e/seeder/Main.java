package com.example.seeder;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.datatypes.DistanceRecord;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.ExerciseSessionType;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.StepsRecord;
import android.health.connect.datatypes.units.Length;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.util.Log;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** adb shell am start -n com.example.seeder/.Main --ei steps 4321 [--ez run true] [--ei evening 900] */
public class Main extends Activity {
    private static final String[] PERMISSIONS = {
        "android.permission.health.WRITE_STEPS", "android.permission.health.WRITE_EXERCISE", "android.permission.health.WRITE_DISTANCE"
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Asked for the way a real fitness app does, which also puts this app on Health Connect's list of sources.
        if (checkSelfPermission(PERMISSIONS[0]) == PackageManager.PERMISSION_GRANTED) write();
        else requestPermissions(PERMISSIONS, 1);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        write();
    }

    private void write() {
        ZoneId zone = ZoneId.systemDefault();
        Instant now = Instant.now();
        List<Record> records = new ArrayList<>();
        int steps = getIntent().getIntExtra("steps", 0);
        // One second long, so that two batches never overlap: Health Connect counts shared time only once.
        records.add(new StepsRecord.Builder(meta(), now.minusSeconds(1), now, steps).build());
        if (getIntent().getBooleanExtra("run", false)) {
            Instant start = LocalDate.now(zone).minusDays(1).atTime(7, 0).atZone(zone).toInstant();
            Instant end = start.plus(Duration.ofMinutes(31));
            records.add(new ExerciseSessionRecord.Builder(meta(), start, end, ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING).setTitle("Emulator run").build());
            records.add(new DistanceRecord.Builder(meta(), start, end, Length.fromMeters(5200)).build());
            records.add(new StepsRecord.Builder(meta(), start, end, 5600).build());
        }
        int evening = getIntent().getIntExtra("evening", 0);
        if (evening > 0) {
            // 9 PM yesterday, saved with UTC as its clock, by which it is already today. Some phones save their own step count like this.
            Instant start = LocalDate.now(zone).minusDays(1).atTime(21, 0).atZone(zone).toInstant();
            records.add(new StepsRecord.Builder(meta(), start, start.plus(Duration.ofMinutes(10)), evening).setStartZoneOffset(ZoneOffset.UTC).setEndZoneOffset(ZoneOffset.UTC).build());
        }
        getSystemService(HealthConnectManager.class).insertRecords(records, getMainExecutor(), new OutcomeReceiver<InsertRecordsResponse, HealthConnectException>() {
            @Override
            public void onResult(InsertRecordsResponse r) {
                Log.i("Seeder", "wrote " + r.getRecords().size());
                // The total, for the test to read: see walked() in drive.mjs.
                SharedPreferences saved = getSharedPreferences("steps", MODE_PRIVATE);
                saved.edit().putInt("total", saved.getInt("total", 0) + steps).commit();
                finish();
            }

            @Override
            public void onError(HealthConnectException e) {
                Log.e("Seeder", "failed " + e.getMessage(), e);
                finish();
            }
        });
    }

    private static Metadata meta() {
        return new Metadata.Builder().build();
    }
}
