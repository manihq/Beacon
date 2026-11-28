# WorkManager instantiates the worker by name.
-keep class com.maniramesh.beacon.internal.upload.UploadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
