package com.example.ironpath.dev

import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.example.ironpath.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Adds made-up workouts in the private preview build. The manifest limits it to adb; see
 * docs/feat11.4.8-large-history-restore.md.
 */
@AndroidEntryPoint
class SyntheticHistoryActivity : ComponentActivity() {
    @Inject lateinit var seeder: SyntheticHistorySeeder

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { setText(R.string.synthetic_history_adding) }
        setContentView(status)
        val workouts = intent.getIntExtra(WORKOUTS_EXTRA, 0)
        lifecycleScope.launch {
            val result =
                try {
                    val added = withContext(Dispatchers.IO) { seeder.growTo(workouts) }
                    "Done: $added workouts added, $workouts in total"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    "Failed: ${failure.javaClass.simpleName}. Nothing was added."
                }
            status.text = result
            Log.i(TAG, result)
        }
    }

    private companion object {
        const val WORKOUTS_EXTRA = "workouts"
        const val TAG = "SyntheticHistory"
    }
}
